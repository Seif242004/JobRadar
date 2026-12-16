package com.jobradar.tailoring.domain.text;

import java.text.Normalizer;
import java.util.Locale;

/** Small text helpers shared by the domain rules. */
public final class Texts {

    private Texts() {}

    /** Collapses runs of whitespace (including non-breaking spaces) into one space and trims. */
    public static String collapse(String value) {
        return value == null ? "" : value.replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    public static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Lower-case, accent-free form used for comparisons: "Expérience" and "EXPERIENCE" both become
     * "experience". Non-Latin scripts pass through unchanged apart from their diacritics.
     */
    public static String fold(String value) {
        String decomposed = Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKD);
        return decomposed.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }
}
