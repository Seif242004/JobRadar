package com.jobradar.agent.domain;

import java.util.Locale;

/**
 * What a conversation is for. The mode picks the system prompt and the tools on offer; it is fixed when
 * the conversation starts.
 */
public enum ConversationMode {
    /** The copilot: search, explain, tailor, propose, prepare. */
    GENERAL,
    /** The guided CV interview that turns the user's answers into draft bullets. */
    CV_BUILDER;

    /**
     * Lenient parsing for request bodies: {@code null} means GENERAL, and the web app's older name
     * {@code DEFAULT} is accepted as an alias.
     */
    public static ConversationMode parse(String value) {
        if (value == null || value.isBlank()) {
            return GENERAL;
        }
        String key = value.strip().toUpperCase(Locale.ROOT).replace('-', '_');
        if (key.equals("DEFAULT")) {
            return GENERAL;
        }
        try {
            return valueOf(key);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("mode must be GENERAL or CV_BUILDER");
        }
    }
}
