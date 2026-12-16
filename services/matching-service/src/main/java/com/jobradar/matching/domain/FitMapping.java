package com.jobradar.matching.domain;

import java.util.List;
import java.util.OptionalDouble;

/**
 * How cosine similarity becomes a 0 to 100 fit (v1): the mean similarity of the user's nearest bullets,
 * mapped linearly from [floor, ceiling] onto [0, 100] and clamped. Real embedding models rarely give
 * related texts more than 0.7 or unrelated ones less than 0.3, so the raw value would waste the scale.
 *
 * @param similarityFloor   mean similarity mapped to fit 0
 * @param similarityCeiling mean similarity mapped to fit 100
 */
public record FitMapping(double similarityFloor, double similarityCeiling) {

    public static final FitMapping DEFAULT = new FitMapping(0.30, 0.70);

    public FitMapping {
        if (similarityCeiling <= similarityFloor) {
            throw new IllegalArgumentException("similarity ceiling must be above the floor");
        }
    }

    /** Linear map of [floor, ceiling] onto [0, 100], clamped. */
    public double toFit(double similarity) {
        double fit = (similarity - similarityFloor) / (similarityCeiling - similarityFloor) * 100.0;
        return Math.max(0.0, Math.min(100.0, fit));
    }

    /** Fit of the nearest bullets, empty when there are none (no embeddings on either side). */
    public OptionalDouble fitOf(List<NearBullet> nearest) {
        OptionalDouble mean = nearest.stream().mapToDouble(NearBullet::similarity).average();
        return mean.isPresent() ? OptionalDouble.of(toFit(mean.getAsDouble())) : OptionalDouble.empty();
    }
}
