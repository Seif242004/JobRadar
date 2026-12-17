package com.jobradar.matching.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The ranker's transparent fallback, in Java: the same weighted sum as ranker-service's
 * {@code heuristic-v1} (services/ranker-service/src/jobradar_ranker/application/scoring.py), so a
 * deployment without the Python service (the one-JVM free deploy) still ranks by title, level,
 * location and freshness instead of by text similarity alone.
 *
 * <p>Keep the weights and the normalisation in step with the Python copy; HeuristicRankerTest pins
 * the shared reference values.
 */
public final class HeuristicRanker {

    public static final String VERSION = "heuristic-v1";

    static final Map<String, Double> WEIGHTS = weights();

    /** A 30-day-old posting maps to 1 on the log age scale; the scale is capped at 2. */
    private static final double AGE_SCALE_HOURS = 720.0;
    private static final double AGE_CAP = 2.0;

    private HeuristicRanker() {}

    /** @param features the wire map of {@link Features#toMap()}; missing keys count as 0 */
    public static double score(Map<String, Object> features) {
        Map<String, Double> parts = new LinkedHashMap<>();
        // Similarities can be negative; for a score a negative cosine is simply "no fit".
        parts.put("embeddingFit", Math.max(0, clamp(num(features, "embeddingFit"), -1, 1)));
        parts.put("bestBulletSimilarity", Math.max(0, clamp(num(features, "bestBulletSimilarity"), -1, 1)));
        parts.put("titleRoleMatch", clamp(num(features, "titleRoleMatch"), 0, 1));
        parts.put("levelMatch", clamp(num(features, "levelMatch"), 0, 1));
        parts.put("locationMatch", clamp(num(features, "locationMatch"), 0, 1));
        parts.put("watchlisted", clamp(num(features, "watchlisted"), 0, 1));
        parts.put("sourcePrior", clamp(num(features, "sourcePrior"), 0, 1));
        double ageLog = clamp(Math.log1p(Math.max(0, num(features, "ageHours"))) / Math.log1p(AGE_SCALE_HOURS),
                0, AGE_CAP);
        // ageLog is 0 for a brand-new posting and 1 at 30 days: freshness is its complement.
        parts.put("freshness", Math.max(0, 1 - ageLog / (AGE_CAP / 2)));
        // A missing LLM opinion spreads its weight over the others instead of counting as 0.
        if (features.get("llmFit") instanceof Number llm && Double.isFinite(llm.doubleValue())) {
            parts.put("llmFit", clamp(llm.doubleValue(), 0, 1));
        }
        double total = 0;
        double sum = 0;
        for (var part : parts.entrySet()) {
            double weight = WEIGHTS.get(part.getKey());
            total += weight;
            sum += weight * part.getValue();
        }
        return clamp(sum / total, 0, 1);
    }

    private static double num(Map<String, Object> features, String key) {
        return features.get(key) instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : 0;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    private static Map<String, Double> weights() {
        Map<String, Double> w = new LinkedHashMap<>();
        w.put("embeddingFit", 0.30);
        w.put("bestBulletSimilarity", 0.15);
        w.put("titleRoleMatch", 0.15);
        w.put("levelMatch", 0.08);
        w.put("locationMatch", 0.08);
        w.put("watchlisted", 0.04);
        w.put("sourcePrior", 0.05);
        w.put("freshness", 0.05);
        w.put("llmFit", 0.10);
        return Map.copyOf(w);
    }
}
