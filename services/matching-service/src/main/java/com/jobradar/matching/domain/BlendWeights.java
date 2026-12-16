package com.jobradar.matching.domain;

/**
 * Weights of the three fit signals. They need not sum to one: {@link #blend} renormalises them over the
 * signals that are actually present, so a missing ranker or LLM never drags the fit towards zero.
 */
public record BlendWeights(double embedding, double ranker, double llm) {

    public BlendWeights {
        if (embedding < 0 || ranker < 0 || llm < 0) {
            throw new IllegalArgumentException("blend weights must not be negative");
        }
    }

    public static final BlendWeights NONE = new BlendWeights(0, 0, 0);

    /**
     * Weighted mean of the present signals. Absent signals get weight 0 and the rest are rescaled to sum
     * to one; the effective weights are returned so the explanation shows exactly what was used.
     */
    public Blend blend(Signals signals) {
        double we = signals.embedding() == null ? 0 : embedding;
        double wr = signals.ranker() == null ? 0 : ranker;
        double wl = signals.llm() == null ? 0 : llm;
        double total = we + wr + wl;
        if (total == 0) {
            // No usable signal (no embeddings yet, or every weight of a present signal is zero).
            return new Blend(null, NONE);
        }
        double fit = (we * value(signals.embedding()) + wr * value(signals.ranker()) + wl * value(signals.llm())) / total;
        return new Blend(Math.max(0, Math.min(100, fit)), new BlendWeights(we / total, wr / total, wl / total));
    }

    private static double value(Double signal) {
        return signal == null ? 0 : signal;
    }

    /** The fit signals on the 0 to 100 scale; null when a signal is unavailable. */
    public record Signals(Double embedding, Double ranker, Double llm) {}

    /** The blended fit (null without any signal) and the weights that produced it. */
    public record Blend(Double fit, BlendWeights effective) {}
}
