package com.jobradar.matching.application;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.matching.application.LlmReranker.Outcome;
import com.jobradar.matching.application.MatchExplanation.BulletRef;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.Previous;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.application.port.RankerGateway;
import com.jobradar.matching.config.MatchingProperties;
import com.jobradar.matching.domain.Bands;
import com.jobradar.matching.domain.BlendWeights;
import com.jobradar.matching.domain.BlendWeights.Blend;
import com.jobradar.matching.domain.BlendWeights.Signals;
import com.jobradar.matching.domain.Eligibility;
import com.jobradar.matching.domain.EligibilityFilter;
import com.jobradar.matching.domain.FeatureCalculator;
import com.jobradar.matching.domain.Features;
import com.jobradar.matching.domain.HeuristicRanker;
import com.jobradar.matching.domain.NearBullet;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.Track;
import com.jobradar.matching.domain.TrackMatcher;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.StringJoiner;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The scoring pipeline for one (user, posting):
 *
 * <ol>
 *   <li>hard eligibility filters; an ineligible posting costs no model call</li>
 *   <li>embedding fit: mean similarity of the 5 nearest bullets, mapped onto 0 to 100</li>
 *   <li>the ranker's feature vector and score; when ranker-service cannot answer, its heuristic-v1 run
 *       here ({@link HeuristicRanker}), still listed as degraded</li>
 *   <li>LLM rerank, only when the embedding fit is at least 55</li>
 *   <li>blend of the available signals with the configured weights, renormalised</li>
 *   <li>best track, then the match row and {@code match.scored} in one transaction</li>
 * </ol>
 *
 * <p>Only matches worth showing are stored. A posting that a user's filters reject leaves no row and no
 * event, unless it was on their list before: of 12,551 stored verdicts on the live database, 12,323 were
 * rejections nobody ever saw. {@link MatchLookup} works out the reason again when someone asks.
 *
 * <p>Every downstream failure removes one signal instead of failing the match, and is listed in the
 * explanation. Vectors are not created here: callers embed once up front (see {@link EmbeddingService}).
 */
@Service
public class MatchScorer {

    private final BulletStore bullets;
    private final CvLines cvLines;
    private final MatchStore matches;
    private final RankerGateway ranker;
    private final LlmReranker reranker;
    private final MatchRecorder recorder;
    private final MatchingProperties properties;
    private final Clock clock;

    public MatchScorer(BulletStore bullets, CvLines cvLines, MatchStore matches, RankerGateway ranker, LlmReranker reranker,
            MatchRecorder recorder, MatchingProperties properties, Clock clock) {
        this.bullets = bullets;
        this.cvLines = cvLines;
        this.matches = matches;
        this.ranker = ranker;
        this.reranker = reranker;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    /** Call when the user's CV lines may have changed, before scoring them again. */
    public void linesChanged(UUID userId) {
        cvLines.forget(userId);
    }

    /**
     * Scores one posting for every user it suits, and takes it off the lists of those it no longer does.
     * The filters run in memory; the database is asked once for all users, not once for each.
     *
     * @return how many users it was scored for
     */
    public int scoreForUsers(List<UserMatchingProfile> everyone, PostingSnapshot posting, ScoreOptions options) {
        Map<UUID, Previous> previous = matches.previousByUser(posting.id());
        Instant now = clock.instant();
        List<UserMatchingProfile> suited = new ArrayList<>();
        List<UserMatchingProfile> concerned = new ArrayList<>();
        for (UserMatchingProfile user : everyone) {
            boolean eligible = EligibilityFilter.check(posting, user.preferences(), now).eligible();
            if (eligible) {
                suited.add(user);
            }
            if (eligible || previous.containsKey(user.userId())) {
                concerned.add(user);
            }
        }
        Map<UUID, List<NearBullet>> nearest = bullets.nearestByUser(
                suited.stream().map(UserMatchingProfile::userId).toList(), posting.id(), properties.fit().topBullets());
        return FanOut.forEach(concerned, "posting " + posting.id() + " for user", user -> score(user, posting, options,
                previous.get(user.userId()), near(user, posting, nearest.get(user.userId()))));
    }

    /** Scores several postings for one user; {@code previous} is what earlier scoring left, by posting. */
    public int scoreForUser(UserMatchingProfile user, List<PostingSnapshot> postings, Map<UUID, Previous> previous,
            ScoreOptions options) {
        Map<UUID, List<NearBullet>> nearest = bullets.nearestByPosting(user.userId(),
                postings.stream().map(PostingSnapshot::id).toList(), properties.fit().topBullets());
        return FanOut.forEach(postings, "user " + user.userId() + " for posting", posting -> score(user, posting, options,
                previous.get(posting.id()), near(user, posting, nearest.get(posting.id()))));
    }

    /** Without the user's word no AI model reads their lines, so shared words stand in for closeness of meaning. */
    private List<NearBullet> near(UserMatchingProfile user, PostingSnapshot posting, List<NearBullet> byMeaning) {
        if (byMeaning != null) {
            return byMeaning;
        }
        return user.preferences().aiConsent() ? List.of()
                : cvLines.nearest(user.userId(), posting, properties.fit().topBullets());
    }

    /**
     * @param previous the last verdict on this pair, or null when there is none
     * @param nearest  the user's bullets nearest to the posting
     */
    ScoredMatch score(UserMatchingProfile user, PostingSnapshot posting, ScoreOptions options, Previous previous,
            List<NearBullet> nearest) {
        Instant now = clock.instant();
        Duration age = posting.age(now);
        Eligibility eligibility = EligibilityFilter.check(posting, user.preferences(), now);
        if (!eligibility.eligible()) {
            return reject(user, posting, eligibility, previous, now, age);
        }
        List<String> degraded = new ArrayList<>(options.upstreamDegraded());

        // Embedding fit.
        Double embeddingFit = boxed(properties.fit().mapping().fitOf(nearest));

        // Ranker. It scores before the LLM, so its llmFit feature is always null.
        Features features = FeatureCalculator.compute(posting, user.preferences(), user.watchlist(), nearest,
                embeddingFit, properties.sourcePrior(posting.source()), now);
        Double rankerScore = null;
        String rankerModel = null;
        try {
            RankerGateway.Score score = ranker.score(user.userId(), posting.id(), features.toMap());
            rankerScore = Math.max(0, Math.min(1, score.score())) * 100.0;
            rankerModel = score.model();
        } catch (DownstreamException e) {
            degraded.add("ranker:" + e.reason());
            // The ranker's own untrained heuristic stands in, so titles, levels and places still count.
            // Without an embedding fit there is nothing to rank on yet, as in v1.
            if (embeddingFit != null) {
                rankerScore = HeuristicRanker.score(features.toMap()) * 100.0;
                rankerModel = HeuristicRanker.VERSION;
            }
        }

        // LLM rerank of the postings that already look relevant.
        LlmResult llm = rerank(user, posting, nearest, embeddingFit, options, previous, degraded);
        features = features.withLlmFit(llm.fit());

        BlendWeights configured = properties.weights().blendWeights();
        Blend blend = configured.blend(new Signals(embeddingFit, rankerScore, llm.fit()));
        Track track = TrackMatcher.bestTrack(user.tracks(), posting).orElse(null);
        String reason = llm.reason() != null ? llm.reason() : fallbackReason(nearest, embeddingFit);

        Band band = Bands.classify(age, blend.fit(), posting.deadline());
        double priority = blend.fit() == null ? 0 : Bands.priority(blend.fit(), age);
        MatchExplanation explanation = new MatchExplanation(eligibility.reason(), blend.effective(), configured,
                degraded, nearest.stream().map(b -> new BulletRef(b.bulletId(), b.similarity())).toList(), reason);
        MatchRecord record = new MatchRecord(user.userId(), posting.id(), true, null, embeddingFit, rankerScore,
                llm.fit(), llm.reason(), blend.fit(), features.toMap(), explanation, track == null ? null : track.id(),
                nearest.stream().map(NearBullet::bulletId).toList(), Bands.rankKey(blend.fit(), posting.reference()),
                band.name(), now, modelVersion(rankerModel, llm.model()), null);
        recorder.record(record, isNews(previous, band, blend.fit()) ? new MatchScored(user.userId(), posting.id(), true,
                blend.fit(), rankerScore, band, priority, reason, age.toMinutes()) : null);
        return new ScoredMatch(record, band, priority);
    }

    /** A fit that moved by less than this is the same match to everyone downstream. */
    private static final double SAME_FIT = 1.0;

    /**
     * Whether alerts and automatic CVs should hear about this verdict. They act on fresh matches only, so a
     * match that is and was in the backlog is not news, and neither is a re-score that changed nothing.
     */
    static boolean isNews(Previous previous, Band band, Double fit) {
        boolean listed = previous != null && previous.eligible();
        if (!listed) {
            return band != Band.BACKLOG;
        }
        if (!band.name().equals(previous.band())) {
            return true;
        }
        if (band == Band.BACKLOG) {
            return false;
        }
        return fit == null || previous.fitScore() == null ? !Objects.equals(fit, previous.fitScore())
                : Math.abs(fit - previous.fitScore()) >= SAME_FIT;
    }

    private LlmResult rerank(UserMatchingProfile user, PostingSnapshot posting, List<NearBullet> nearest,
            Double embeddingFit, ScoreOptions options, Previous previous, List<String> degraded) {
        if (embeddingFit == null || embeddingFit < properties.fit().rerankMinFit()) {
            return LlmResult.NONE;
        }
        if (options.reuseLlmVerdict() && previous != null && previous.llmFit() != null) {
            return new LlmResult(previous.llmFit(), previous.llmReason(), null);
        }
        if (!user.preferences().aiConsent()) {
            return LlmResult.NONE;
        }
        Outcome outcome = reranker.rerank(user.userId(), posting, nearest);
        if (outcome.degraded() != null) {
            degraded.add(outcome.degraded());
        }
        return outcome.verdict()
                .map(v -> new LlmResult((double) v.fit(), v.reason(), outcome.model()))
                .orElse(new LlmResult(null, null, outcome.model()));
    }

    /**
     * Re-runs only the hard filters on a match already shown, so a rule added later (a role that is
     * not tech after all) takes it off the list without re-scoring every posting.
     *
     * @return whether the match is now ineligible and was taken off the list
     */
    public boolean recheckEligibility(UserMatchingProfile user, StoredMatch stored) {
        PostingSnapshot posting = stored.posting();
        Instant now = clock.instant();
        Eligibility eligibility = EligibilityFilter.check(posting, user.preferences(), now);
        if (eligibility.eligible()) {
            return false;
        }
        MatchRecord shown = stored.match();
        reject(user, posting, eligibility, new Previous(true, shown.scoredBand(), shown.fitScore(), shown.llmFit(),
                shown.llmReason(), shown.lastFeedback() != null), now, posting.age(now));
        return true;
    }

    /**
     * The filters turn the posting down. Nothing to store when it was never on the user's list; a match the
     * user acted on is kept, marked ineligible, and any other is removed.
     */
    private ScoredMatch reject(UserMatchingProfile user, PostingSnapshot posting, Eligibility eligibility,
            Previous previous, Instant now, Duration age) {
        MatchRecord record = ineligible(user.userId(), posting, eligibility.reason(), now);
        if (previous != null) {
            // Alerts waiting on the match must stop; the backlog has none.
            MatchScored event = previous.eligible() && !Band.BACKLOG.name().equals(previous.band())
                    ? new MatchScored(user.userId(), posting.id(), false, null, null, Band.INELIGIBLE, 0,
                            eligibility.reason(), age.toMinutes())
                    : null;
            if (previous.rated()) {
                recorder.record(record, event);
            } else {
                recorder.remove(user.userId(), posting.id(), event);
            }
        }
        return new ScoredMatch(record, Band.INELIGIBLE, 0);
    }

    /** The verdict on a posting the filters turn down. */
    static MatchRecord ineligible(UUID userId, PostingSnapshot posting, String reason, Instant now) {
        return new MatchRecord(userId, posting.id(), false, reason, null, null, null, null, null, null,
                MatchExplanation.ineligible(reason), null, List.of(), Bands.rankKey(null, posting.reference()),
                Band.INELIGIBLE.name(), now, null, null);
    }

    private static String fallbackReason(List<NearBullet> nearest, Double embeddingFit) {
        if (embeddingFit == null) {
            return "No fit score yet: ranked by freshness alone";
        }
        // Shown to the user as the fit reason, so it says what it means in plain words.
        int n = nearest.size();
        return n == 0 ? "Close to the skills in your CV"
                : "Close to " + n + (n == 1 ? " line" : " lines") + " in your CV";
    }

    private static String modelVersion(String rankerModel, String llmModel) {
        StringJoiner joiner = new StringJoiner(";");
        if (rankerModel != null) {
            joiner.add("ranker=" + rankerModel);
        }
        if (llmModel != null) {
            joiner.add("llm=" + llmModel);
        }
        return joiner.length() == 0 ? null : joiner.toString();
    }

    private static Double boxed(OptionalDouble value) {
        return value.isPresent() ? value.getAsDouble() : null;
    }

    private record LlmResult(Double fit, String reason, String model) {
        static final LlmResult NONE = new LlmResult(null, null, null);
    }
}
