package com.jobradar.matching.application;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.matching.application.LlmReranker.Outcome;
import com.jobradar.matching.application.MatchExplanation.BulletRef;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.MatchStore;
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
import java.util.OptionalDouble;
import java.util.StringJoiner;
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
 * Every downstream failure removes one signal instead of failing the match, and is listed in the
 * explanation. Vectors are not created here: callers embed once up front (see {@link EmbeddingService}).
 */
@Service
public class MatchScorer {

    private final BulletStore bullets;
    private final MatchStore matches;
    private final RankerGateway ranker;
    private final LlmReranker reranker;
    private final MatchRecorder recorder;
    private final MatchingProperties properties;
    private final Clock clock;

    public MatchScorer(BulletStore bullets, MatchStore matches, RankerGateway ranker, LlmReranker reranker,
            MatchRecorder recorder, MatchingProperties properties, Clock clock) {
        this.bullets = bullets;
        this.matches = matches;
        this.ranker = ranker;
        this.reranker = reranker;
        this.recorder = recorder;
        this.properties = properties;
        this.clock = clock;
    }

    public ScoredMatch score(UserMatchingProfile user, PostingSnapshot posting, ScoreOptions options) {
        Instant now = clock.instant();
        Duration age = posting.age(now);
        Eligibility eligibility = EligibilityFilter.check(posting, user.preferences(), now);
        if (!eligibility.eligible()) {
            return recordIneligible(user, posting, eligibility, now, age);
        }
        List<String> degraded = new ArrayList<>(options.upstreamDegraded());

        // Embedding fit.
        List<NearBullet> nearest = bullets.nearest(user.userId(), posting.id(), properties.fit().topBullets());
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
        LlmResult llm = rerank(user, posting, nearest, embeddingFit, options, degraded);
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
        recorder.record(record, new MatchScored(user.userId(), posting.id(), true, blend.fit(), rankerScore, band,
                priority, reason, age.toMinutes()));
        return new ScoredMatch(record, band, priority);
    }

    private LlmResult rerank(UserMatchingProfile user, PostingSnapshot posting, List<NearBullet> nearest,
            Double embeddingFit, ScoreOptions options, List<String> degraded) {
        if (embeddingFit == null || embeddingFit < properties.fit().rerankMinFit()) {
            return LlmResult.NONE;
        }
        if (options.reuseLlmVerdict()) {
            var previous = matches.find(user.userId(), posting.id())
                    .map(MatchStore.StoredMatch::match)
                    .filter(m -> m.llmFit() != null);
            if (previous.isPresent()) {
                return new LlmResult(previous.get().llmFit(), previous.get().llmReason(), null);
            }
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
     * @return whether the match is now ineligible and was recorded so
     */
    public boolean recheckEligibility(UserMatchingProfile user, PostingSnapshot posting) {
        Instant now = clock.instant();
        Eligibility eligibility = EligibilityFilter.check(posting, user.preferences(), now);
        if (eligibility.eligible()) {
            return false;
        }
        recordIneligible(user, posting, eligibility, now, posting.age(now));
        return true;
    }

    private ScoredMatch recordIneligible(UserMatchingProfile user, PostingSnapshot posting, Eligibility eligibility,
            Instant now, Duration age) {
        MatchRecord record = new MatchRecord(user.userId(), posting.id(), false, eligibility.reason(), null, null,
                null, null, null, null, MatchExplanation.ineligible(eligibility.reason()), null, List.of(),
                Bands.rankKey(null, posting.reference()), Band.INELIGIBLE.name(), now, null, null);
        recorder.record(record, new MatchScored(user.userId(), posting.id(), false, null, null, Band.INELIGIBLE, 0,
                eligibility.reason(), age.toMinutes()));
        return new ScoredMatch(record, Band.INELIGIBLE, 0);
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
