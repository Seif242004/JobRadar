package com.jobradar.matching.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.ProfileDirectory;
import com.jobradar.matching.application.port.ProfileDirectory.Bullet;
import com.jobradar.matching.application.port.ProfileDirectory.Profile;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Keeps matching's projection of a profile current and re-scores the user's open postings: refreshes
 * the preferences snapshot, re-embeds only the bullets whose text changed (by hash), then scores every
 * open posting inside the user's age window.
 */
@Service
public class ProfileSync {

    private static final Logger log = LoggerFactory.getLogger(ProfileSync.class);

    private final ProfileDirectory directory;
    private final UserProfileStore users;
    private final BulletStore bullets;
    private final PostingStore postings;
    private final EmbeddingService embeddings;
    private final MatchScorer scorer;
    private final Clock clock;

    public ProfileSync(ProfileDirectory directory, UserProfileStore users, BulletStore bullets, PostingStore postings,
            EmbeddingService embeddings, MatchScorer scorer, Clock clock) {
        this.directory = directory;
        this.users = users;
        this.bullets = bullets;
        this.postings = postings;
        this.embeddings = embeddings;
        this.scorer = scorer;
        this.clock = clock;
    }

    /** @param changed what changed; null or empty is treated as everything */
    public void onProfileChanged(UUID userId, Set<ProfileSection> changed) {
        var found = directory.find(userId);
        if (found.isEmpty()) {
            log.info("Profile {} not found; nothing to match for", userId);
            return;
        }
        Profile profile = found.get();
        Instant now = clock.instant();
        UserMatchingProfile user = new UserMatchingProfile(userId, profile.preferences(), profile.tracks(),
                profile.watchlist());
        users.upsert(user, now);
        boolean bulletsChanged = syncBullets(profile, now);

        List<String> degraded = new ArrayList<>();
        try {
            embeddings.ensureBullets(userId);
        } catch (DownstreamException e) {
            degraded.add("embedding:" + e.reason());
        }
        Instant since = now.minus(Duration.ofDays(user.preferences().maxPostingAgeDays()));
        List<PostingSnapshot> open = postings.findOpenSince(since);
        try {
            // Also recovers postings whose embedding failed when they were ingested.
            embeddings.ensurePostings(open);
        } catch (DownstreamException e) {
            if (!degraded.contains("embedding:" + e.reason())) {
                degraded.add("embedding:" + e.reason());
            }
        }

        // The LLM verdict reads the posting and the bullets only: keep it when the bullets did not change.
        boolean bulletsMayHaveChanged = changed == null || changed.isEmpty()
                || changed.contains(ProfileSection.BULLETS) || bulletsChanged;
        ScoreOptions options = new ScoreOptions(!bulletsMayHaveChanged, degraded);
        int scored = FanOut.forEach(open, "user " + userId + " for posting",
                posting -> scorer.score(user, posting, options));
        log.info("Re-scored {} of {} open postings for user {}", scored, open.size(), userId);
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
            changed |= !hash.equals(before.get(bullet.id()));
            bullets.upsert(profile.userId(), bullet.id(), bullet.text(), hash, now);
        }
        bullets.deleteOthers(profile.userId(), usable.stream().map(Bullet::id).toList());
        return changed;
    }
}
