package com.jobradar.matching.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.Previous;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.ProfileDirectory;
import com.jobradar.matching.application.port.ProfileDirectory.Bullet;
import com.jobradar.matching.application.port.ProfileDirectory.Profile;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.EligibilityFilter;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Keeps matching's projection of a profile current and re-scores the user's open postings: refreshes
 * the preferences snapshot, re-embeds only the bullets whose text changed (by hash), then scores the open
 * postings inside the user's age window that their filters may accept.
 */
@Service
public class ProfileSync {

    private static final Logger log = LoggerFactory.getLogger(ProfileSync.class);

    /** Postings held in memory with their text at a time. */
    static final int BATCH_SIZE = 100;

    private final ProfileDirectory directory;
    private final UserProfileStore users;
    private final BulletStore bullets;
    private final PostingStore postings;
    private final MatchStore matches;
    private final EmbeddingService embeddings;
    private final MatchScorer scorer;
    private final Clock clock;

    public ProfileSync(ProfileDirectory directory, UserProfileStore users, BulletStore bullets, PostingStore postings, MatchStore matches,
            EmbeddingService embeddings, MatchScorer scorer, Clock clock) {
        this.directory = directory;
        this.users = users;
        this.bullets = bullets;
        this.postings = postings;
        this.matches = matches;
        this.embeddings = embeddings;
        this.scorer = scorer;
        this.clock = clock;
    }

    /**
     * A sync reads the whole profile, so the first event of a burst (filling in a profile announces a dozen
     * changes within a minute) already brings the later ones along: an event that finds nothing new since the
     * last sync ends here. Postings that arrived meanwhile were scored by their own events.
     *
     * @param changed what changed; null or empty is treated as everything
     */
    public void onProfileChanged(UUID userId, Set<ProfileSection> changed) {
        Instant now = clock.instant();
        var found = directory.find(userId);
        if (found.isEmpty()) {
            log.info("Profile {} not found; nothing to match for", userId);
            return;
        }
        Profile profile = found.get();
        UserMatchingProfile user = new UserMatchingProfile(userId, profile.preferences(), profile.tracks(),
                profile.watchlist());
        // Locks the row until this sync is over, so a second event of the same burst sees its result.
        Optional<UserMatchingProfile> before = users.findForUpdate(userId);
        boolean known = before.filter(user::equals).isPresent();
        boolean bulletsChanged = syncBullets(profile, now);
        // Without their word, no line of the CV goes to the AI model: matching uses the built-in rules.
        boolean aiMayRead = user.preferences().aiConsent();
        boolean settled = !bulletsChanged && !(aiMayRead && embeddings.hasPendingBullets(userId));
        if (known && settled) {
            log.debug("Nothing new in profile {} since its last sync", userId);
            return;
        }
        users.upsert(user, now);
        if (settled && before.filter(b -> onlyExcludesMore(user, b)).isPresent()) {
            // Hiding a company or a word: no posting is new to them, so nothing needs scoring or its text read.
            long removed = matches.outlines(userId).stream()
                    .filter(m -> EligibilityFilter.excluded(m.posting(), user.preferences()) != null)
                    .filter(m -> scorer.recheckEligibility(user, m))
                    .count();
            log.info("Took {} matches off the list of user {} after new exclusions", removed, userId);
            return;
        }

        scorer.linesChanged(userId);
        List<String> degraded = new ArrayList<>();
        try {
            if (aiMayRead) {
                embeddings.ensureBullets(userId);
            }
        } catch (DownstreamException e) {
            degraded.add("embedding:" + e.reason());
        }
        Instant since = now.minus(Duration.ofDays(user.preferences().maxPostingAgeDays()));
        // Most postings are ruled out by their title, place or date, so their text is never read. The ones
        // already on the user's list are looked at again whatever their outline says.
        Map<UUID, Previous> previous = matches.previousByPosting(userId);
        List<PostingSnapshot> open = postings.outlinesOpenSince(since);
        List<UUID> candidates = open.stream()
                .filter(p -> previous.containsKey(p.id()) || !EligibilityFilter.ruledOut(p, user.preferences(), now))
                .map(PostingSnapshot::id)
                .toList();

        // The LLM verdict reads the posting and the bullets only: keep it when the bullets did not change.
        boolean bulletsMayHaveChanged = changed == null || changed.isEmpty()
                || changed.contains(ProfileSection.BULLETS) || bulletsChanged;
        int scored = score(user, candidates, previous, new ScoreOptions(!bulletsMayHaveChanged, degraded));
        // A shorter age limit also reaches matches older than the window just read.
        matches.expire(now);
        users.markChecked(userId, EligibilityFilter.VERSION);
        log.info("Re-scored {} candidates of {} open postings for user {}", scored, open.size(), userId);
    }

    /**
     * Scores the open postings the user was never matched with. For after a release that lets more postings
     * through: nothing about the profile changed, so nothing else would look at them again.
     *
     * @return how many were looked at
     */
    int scoreNewlyAccepted(UserMatchingProfile user) {
        Instant now = clock.instant();
        Map<UUID, Previous> previous = matches.previousByPosting(user.userId());
        List<UUID> candidates = postings.outlinesOpenSince(now.minus(Duration.ofDays(user.preferences().maxPostingAgeDays())))
                .stream()
                .filter(p -> !previous.containsKey(p.id()) && !EligibilityFilter.ruledOut(p, user.preferences(), now))
                .map(PostingSnapshot::id)
                .toList();
        return score(user, candidates, previous, new ScoreOptions(true, List.of()));
    }

    /** Scores the postings a batch at a time, so only one batch's text is in memory. */
    private int score(UserMatchingProfile user, List<UUID> candidates, Map<UUID, Previous> previous, ScoreOptions options) {
        List<String> degraded = new ArrayList<>(options.upstreamDegraded());
        int scored = 0;
        for (int from = 0; from < candidates.size(); from += BATCH_SIZE) {
            List<PostingSnapshot> batch =
                    postings.findAll(candidates.subList(from, Math.min(candidates.size(), from + BATCH_SIZE)));
            try {
                // Also recovers postings whose embedding failed when they were ingested.
                embeddings.ensurePostings(batch);
            } catch (DownstreamException e) {
                if (!degraded.contains("embedding:" + e.reason())) {
                    degraded.add("embedding:" + e.reason());
                }
            }
            scored += scorer.scoreForUser(user, batch, previous, new ScoreOptions(options.reuseLlmVerdict(), degraded));
        }
        return scored;
    }

    private static boolean onlyExcludesMore(UserMatchingProfile now, UserMatchingProfile before) {
        return now.preferences().onlyExcludesMoreThan(before.preferences()) && now.tracks().equals(before.tracks())
                && now.watchlist().equals(before.watchlist());
    }

    /**
     * Upserts the user's bullets; a changed text hash clears that bullet's vector. Bullets tagged
     * "verify" are dropped: unconfirmed claims must not raise the fit.
     *
     * @return whether any bullet was added, changed or removed
     */
    private boolean syncBullets(Profile profile, Instant now) {
        Map<UUID, String> before = bullets.hashes(profile.userId());
        List<Bullet> usable = profile.bullets().stream()
                .filter(b -> b.id() != null && b.text() != null && !b.text().isBlank() && !b.unverified())
                .toList();
        boolean changed = before.size() != usable.size();
        for (Bullet bullet : usable) {
            String hash = Hashing.sha256(bullet.text());
            if (!hash.equals(before.get(bullet.id()))) {
                changed = true;
                bullets.upsert(profile.userId(), bullet.id(), bullet.text(), hash, now);
            }
        }
        bullets.deleteOthers(profile.userId(), usable.stream().map(Bullet::id).toList());
        return changed;
    }
}
