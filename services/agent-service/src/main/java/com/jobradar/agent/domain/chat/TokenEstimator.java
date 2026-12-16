package com.jobradar.agent.domain.chat;

/**
 * A deliberately crude token count: characters divided by four, rounded up. Close enough for English
 * and JSON with the common tokenizers, and it needs no model-specific vocabulary. Budgets built on it
 * keep a safety margin; the exact count comes back from the gateway's usage after each call.
 */
public final class TokenEstimator {

    public static final int CHARS_PER_TOKEN = 4;

    private TokenEstimator() {}

    public static int tokens(String text) {
        return text == null ? 0 : tokens(text.length());
    }

    public static int tokens(int chars) {
        return (chars + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN;
    }

    public static int chars(int tokens) {
        return tokens * CHARS_PER_TOKEN;
    }
}
