package com.jobradar.matching.domain;

import java.util.Optional;

/**
 * The LLM's judgement of one posting: a fit and a one-line reason. {@link #validate} is the schema the
 * reply must satisfy; anything else is treated as an invalid reply.
 */
public record RerankVerdict(int fit, String reason) {

    public static final int MAX_REASON_CHARS = 140;

    /** Empty unless fit is an integer in [0, 100] and reason is a non-blank line of at most 140 characters. */
    public static Optional<RerankVerdict> validate(Number fit, String reason) {
        if (fit == null || reason == null) {
            return Optional.empty();
        }
        double value = fit.doubleValue();
        if (value != Math.rint(value) || value < 0 || value > 100) {
            return Optional.empty();
        }
        String line = reason.strip();
        if (line.isEmpty() || line.length() > MAX_REASON_CHARS || line.contains("\n")) {
            return Optional.empty();
        }
        return Optional.of(new RerankVerdict((int) value, line));
    }
}
