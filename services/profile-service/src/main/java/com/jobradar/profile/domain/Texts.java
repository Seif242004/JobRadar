package com.jobradar.profile.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Small text helpers shared by the domain rules. */
public final class Texts {

    private Texts() {}

    /** Trims, drops blanks and duplicates (case-insensitive), keeps the first spelling and the order. */
    public static List<String> cleanList(List<String> values) {
        if (values == null) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String value : values) {
            if (value == null) {
                continue;
            }
            String clean = collapse(value);
            if (!clean.isEmpty() && seen.add(clean.toLowerCase(Locale.ROOT))) {
                out.add(clean);
            }
        }
        return List.copyOf(out);
    }

    /** Collapses runs of whitespace (including non-breaking spaces) into one space and trims. */
    public static String collapse(String value) {
        return value == null ? "" : value.replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    /** Null for blank input, otherwise the collapsed text. */
    public static String blankToNull(String value) {
        String clean = collapse(value);
        return clean.isEmpty() ? null : clean;
    }

    /**
     * Lower-case, accent-free form used for comparisons: "Expérience" and "EXPERIENCE" both become
     * "experience". Non-Latin scripts (Arabic) pass through unchanged apart from their diacritics.
     */
    public static String fold(String value) {
        String decomposed = Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKD);
        return decomposed.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    /** Lower-case ASCII slug: "Spring Boot" becomes "spring-boot". */
    public static String slug(String value) {
        String ascii = fold(value).replaceAll("[^\\p{ASCII}]", " ");
        return trimDashes(ascii.replaceAll("[^a-z0-9+#]+", "-"));
    }

    /** Drops leading and trailing dashes with a scan, not a regex, so a long run of them stays linear. */
    private static String trimDashes(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == '-') {
            start++;
        }
        while (end > start && value.charAt(end - 1) == '-') {
            end--;
        }
        return value.substring(start, end);
    }
}
