package com.jobradar.agent.domain;

/** Small string helpers shared by the domain rules. */
public final class Texts {

    private Texts() {}

    /** Cuts {@code text} to at most {@code max} characters, marking the cut with an ellipsis. */
    public static String truncate(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        if (max <= 1) {
            return text.substring(0, Math.max(0, max));
        }
        return text.substring(0, max - 1) + "…";
    }
}
