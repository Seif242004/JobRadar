package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HeuristicRankerTest {

    /** Same order as {@link Features#toMap()}. */
    private static Map<String, Object> features(double embedding, double best, double title, double level,
            double location, double watchlisted, double prior, double ageHours, double length, Double llm) {
        Map<String, Object> map = new HashMap<>();
        map.put("embeddingFit", embedding);
        map.put("bestBulletSimilarity", best);
        map.put("titleRoleMatch", title);
        map.put("levelMatch", level);
        map.put("locationMatch", location);
        map.put("watchlisted", watchlisted);
        map.put("sourcePrior", prior);
        map.put("ageHours", ageHours);
        map.put("descriptionLength", length);
        map.put("llmFit", llm);
        return map;
    }

    @Test
    void weightsAddUpToOne() {
        assertThat(HeuristicRanker.WEIGHTS.values().stream().mapToDouble(Double::doubleValue).sum())
                .isCloseTo(1.0, within(1e-9));
    }

    /** Reference values computed with ranker-service's heuristic-v1, so both copies stay in step. */
    @Test
    void scoresLikeThePythonHeuristic() {
        assertThat(HeuristicRanker.score(features(0.8, 0.7, 1, 1, 1, 0, 0.5, 2, 3000, null)))
                .isCloseTo(0.801836325674039, within(1e-9));
        assertThat(HeuristicRanker.score(features(0.8, 0.7, 0, 0, 0.5, 0, 0.5, 200, 3000, null)))
                .isCloseTo(0.46633916049944385, within(1e-9));
        assertThat(HeuristicRanker.score(features(0.2, 0.1, 1, 1, 1, 1, 0.7, 0, 1000, 0.9)))
                .isCloseTo(0.6, within(1e-9));
        assertThat(HeuristicRanker.score(features(-0.3, -0.2, 0, 0, 0, 0, 0, 5000, 0, null))).isZero();
    }

    @Test
    void aMatchingTitleRanksAboveTheSameTextWithAnotherTitle() {
        double backend = HeuristicRanker.score(features(0.5, 0.5, 1, 1, 1, 0, 0.5, 5, 2000, null));
        double accountant = HeuristicRanker.score(features(0.5, 0.5, 0, 0, 1, 0, 0.5, 5, 2000, null));
        assertThat(backend).isGreaterThan(accountant + 0.15);
    }

    @Test
    void missingKeysCountAsZero() {
        assertThat(HeuristicRanker.score(Map.of())).isBetween(0.0, 1.0);
    }
}
