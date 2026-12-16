package com.jobradar.matching.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One row of {@code match}. Every score is on the 0 to 100 scale (the ranker's [0, 1] is multiplied by 100).
 *
 * @param rankKey    clock-free sort key with the order of priority (see {@code Bands.rankKey})
 * @param scoredBand band at scoring time; the current band is computed when read
 */
public record MatchRecord(
        UUID userId,
        UUID postingId,
        boolean eligible,
        String ineligibleReason,
        Double embeddingFit,
        Double rankerScore,
        Double llmFit,
        String llmReason,
        Double fitScore,
        Map<String, Object> features,
        MatchExplanation explanation,
        UUID trackId,
        List<UUID> bestBulletIds,
        double rankKey,
        String scoredBand,
        Instant scoredAt,
        String modelVersion,
        String lastFeedback) {

    public MatchRecord {
        features = features == null ? Map.of() : features;
        bestBulletIds = bestBulletIds == null ? List.of() : List.copyOf(bestBulletIds);
    }
}
