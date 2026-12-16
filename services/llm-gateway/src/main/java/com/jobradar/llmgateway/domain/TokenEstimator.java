package com.jobradar.llmgateway.domain;

/**
 * Rough token count for providers that report none and for pre-call budget estimates. Four characters per
 * token is the usual rule of thumb for English with BPE tokenizers; it only has to be in the right range.
 */
public final class TokenEstimator {

    private TokenEstimator() {}

    public static int estimate(String text) {
        return text == null || text.isEmpty() ? 0 : Math.max(1, (text.length() + 3) / 4);
    }

    public static int estimateChars(int characters) {
        return characters <= 0 ? 0 : Math.max(1, (characters + 3) / 4);
    }
}
