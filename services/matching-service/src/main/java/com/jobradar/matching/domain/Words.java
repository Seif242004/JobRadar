package com.jobradar.matching.domain;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;

/** Small text helpers shared by the rules. */
public final class Words {

    private Words() {}

    /** Whole-word (or whole-phrase) match, so "ai" does not match "maintain" and "lead" not "leadership". */
    public static boolean containsWord(String lowerText, String word) {
        String needle = lower(word).strip();
        if (needle.isEmpty()) {
            return false;
        }
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(needle) + "(?![\\p{L}\\p{N}])")
                .matcher(lowerText)
                .find();
    }

    public static boolean containsAnyWord(String lowerText, Collection<String> words) {
        return words.stream().anyMatch(word -> containsWord(lowerText, word));
    }

    public static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
