package com.jobradar.matching.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.matching.application.MatchExplanation;
import com.jobradar.matching.application.MatchQueries.MatchStats;
import com.jobradar.matching.application.MatchRecord;
import com.jobradar.matching.application.MatchView;
import com.jobradar.matching.domain.BlendWeights;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.domain.PostingFacets;
import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Response bodies of the match endpoints, and the mapping from the application's views. */
final class MatchResponses {

    private MatchResponses() {}

    /** One row of {@code GET /matches}. */
    record MatchSummary(UUID postingId, String title, String companyName, String location, String remotePolicy,
            Band band, FitLevel fitLevel, double priority, Double fitScore, String reason, long ageMinutes, Instant deadline,
            UUID trackId, FeedbackKind feedback, String kind, String seniority, String field, boolean forStudents,
            String salary, String country, String brief) {}

    /** {@code GET /matches/facets}: value to count per filter, most common first. */
    record Facets(Map<String, Long> countries, Map<String, Long> kinds, Map<String, Long> seniorities,
            Map<String, Long> fields, Map<String, Long> remote, Map<String, Long> companies, long forStudents,
            long withSalary, long total) {}

    /** {@code GET /matches/{postingId}}; {@code features} only on the internal endpoint. */
    record MatchDetail(UUID postingId, String title, String companyName, String location, String remotePolicy,
            String level, String jobType, Instant postedAt, Instant firstSeenAt, Instant deadline, boolean closed,
            boolean eligible, String ineligibleReason, Band band, FitLevel fitLevel, double priority, long ageMinutes, Double fitScore,
            UUID trackId, FeedbackKind feedback, Instant scoredAt, String modelVersion, String kind, String seniority,
            String field, boolean forStudents, String salary, String country, Explanation explanation,
            @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> features) {}

    /**
     * @param signals  each signal on the 0 to 100 scale; null when it was unavailable
     * @param weights  the weights actually used (renormalised over the present signals)
     * @param degraded downstream failures that removed a signal
     */
    record Explanation(Signals signals, BlendWeights weights, BlendWeights configuredWeights,
            List<BestBullet> bestBullets, String reason, String eligibility, Trust trust, List<String> degraded) {}

    record Signals(Double embedding, Double ranker, Double llm) {}

    record BestBullet(UUID bulletId, String text, double similarity) {}

    record Trust(Double score) {}

    record Stats(Map<Band, Long> perBand, Map<FitLevel, Long> perFit, long newHotToday, long total, long saved,
            long hidden) {}

    record FeedbackResponse(UUID id, UUID postingId, FeedbackKind kind, Instant createdAt) {}

    static MatchSummary summary(MatchView view) {
        MatchRecord m = view.stored().match();
        PostingSnapshot p = view.stored().posting();
        PostingFacets f = view.stored().facets();
        return new MatchSummary(p.id(), p.title(), p.companyName(), p.location(), p.remotePolicy(), view.band(),
                view.fitLevel(), round(view.priority()), m.fitScore(), reason(m), view.ageMinutes(), p.deadline(), m.trackId(),
                feedback(m), f.kind(), f.seniority(), f.field(), f.forStudents(), f.salary(), f.country(),
                view.stored().brief());
    }

    static Facets facets(MatchStore.FacetCounts c) {
        return new Facets(c.countries(), c.kinds(), c.seniorities(), c.fields(), c.remote(), c.companies(),
                c.forStudents(), c.withSalary(), c.total());
    }

    static MatchDetail detail(MatchView view, boolean withFeatures) {
        MatchRecord m = view.stored().match();
        PostingSnapshot p = view.stored().posting();
        MatchExplanation e = m.explanation();
        Explanation explanation = new Explanation(
                new Signals(m.embeddingFit(), m.rankerScore(), m.llmFit()),
                e == null ? null : e.weights(),
                e == null ? null : e.configuredWeights(),
                view.bestBullets().stream().map(b -> new BestBullet(b.bulletId(), b.text(), b.similarity())).toList(),
                reason(m),
                e == null ? m.ineligibleReason() : e.eligibility(),
                new Trust(p.trustScore()),
                e == null ? List.of() : e.degraded());
        return new MatchDetail(p.id(), p.title(), p.companyName(), p.location(), p.remotePolicy(), p.level(),
                p.jobType(), p.postedAt(), p.firstSeenAt(), p.deadline(), p.closed(), m.eligible(), m.ineligibleReason(),
                view.band(), view.fitLevel(), round(view.priority()), view.ageMinutes(), m.fitScore(), m.trackId(), feedback(m),
                m.scoredAt(), m.modelVersion(), view.stored().facets().kind(), view.stored().facets().seniority(),
                view.stored().facets().field(), view.stored().facets().forStudents(), view.stored().facets().salary(),
                view.stored().facets().country(), explanation, withFeatures ? m.features() : null);
    }

    static Stats stats(MatchStats stats) {
        return new Stats(stats.perBand(), stats.perFit(), stats.newHotToday(), stats.total(), stats.saved(),
                stats.hidden());
    }

    private static String reason(MatchRecord m) {
        if (!m.eligible()) {
            return m.ineligibleReason();
        }
        return m.explanation() != null && m.explanation().reason() != null ? m.explanation().reason() : m.llmReason();
    }

    private static FeedbackKind feedback(MatchRecord m) {
        return m.lastFeedback() == null ? null : FeedbackKind.valueOf(m.lastFeedback());
    }

    /** Two decimals are plenty for sorting by eye; the order itself comes from the database. */
    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
