package com.jobradar.ingestion.infra.source;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Keyword and location filters shared by the broad job boards (Arbeitnow, Jobicy, Remote OK), which
 * list far more than software work and far more places than a user in Egypt can take.
 */
final class TextFilters {

    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private TextFilters() {}

    /** Lower-cased, trimmed, blank entries dropped: how every filter list is read from config. */
    static List<String> normalised(List<String> values) {
        return values.stream()
                .map(v -> v.strip().toLowerCase(Locale.ROOT))
                .filter(v -> !v.isEmpty())
                .toList();
    }

    /**
     * True when a word of {@code text} starts with one of {@code keywords} (so {@code software} finds the
     * German compound {@code Softwareentwicklung}), or when there are no keywords. Keywords of three letters
     * or fewer ({@code ai}, {@code it}) must be whole words, or they would match half of any board.
     */
    static boolean anyKeyword(String text, List<String> keywords) {
        if (keywords.isEmpty()) {
            return true;
        }
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return keywords.stream().anyMatch(k -> keywordPattern(k).matcher(lower).find());
    }

    /**
     * True when a remote job's stated region is one the user can work from: the region is blank (no
     * limit stated), or it names one of {@code places} ({@code worldwide}, {@code emea}, {@code egypt} …).
     * An empty {@code places} list keeps everything.
     */
    static boolean openTo(String region, List<String> places) {
        if (places.isEmpty() || region == null || region.isBlank()) {
            return true;
        }
        String lower = region.toLowerCase(Locale.ROOT);
        return places.stream().anyMatch(p -> keywordPattern(p).matcher(lower).find());
    }

    /**
     * Whether {@code text}, read as words ("Senior-Java-Developer" is three), has one of {@code words}.
     * An entry of several words ("task creation") is looked for as it stands.
     */
    static boolean hasWord(String text, List<String> words) {
        if (words.isEmpty() || text == null) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> found = Arrays.asList(NOT_A_WORD.split(lower));
        return words.stream().anyMatch(word -> word.contains(" ") ? lower.contains(word) : found.contains(word));
    }

    private static Pattern keywordPattern(String keyword) {
        String tail = keyword.length() <= 3 ? "\\b" : "";
        return Pattern.compile("\\b" + Pattern.quote(keyword) + tail, Pattern.UNICODE_CHARACTER_CLASS);
    }
}
