package com.jobradar.matching.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The years of experience a posting asks for, read from its text: "3+ years", "1–3 years", "0 to 2 yrs",
 * "two years of experience", "خبرة من 2 سنوات". Of a range only the lower end counts, whatever dash it is written with.
 */
final class YearsAsked {

    private static final Map<String, Integer> WORDS = Map.ofEntries(Map.entry("one", 1), Map.entry("two", 2),
            Map.entry("three", 3), Map.entry("four", 4), Map.entry("five", 5), Map.entry("six", 6), Map.entry("seven", 7),
            Map.entry("eight", 8), Map.entry("nine", 9), Map.entry("ten", 10));

    private static final String FIGURE = "(?:\\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten)";

    private static final Pattern YEARS = Pattern.compile(
            "(?<![\\d.,\\w])(" + FIGURE + ")(?:\\s*\\(\\d{1,2}\\))?\\s*(?:\\+|plus\\b|or more\\b)?\\s*"
                    + "(?:(?:years?\\s*)?(?:[-\\u2010-\\u2015]|to\\b|or\\b|إلى|الى)\\s*" + FIGURE + "(?:\\s*\\(\\d{1,2}\\))?\\s*\\+?\\s*)?"
                    + "(?:years?|yrs?|سنوات|سنة|سنه|أعوام|عام)(?![\\p{L}])");

    /** How far from the figure the word "experience" may stand: "10 years in business" is company copy. */
    private static final int NEAR = 40;

    private YearsAsked() {}

    /** Every figure that talks about experience, in the order of the text. */
    static List<Integer> all(String description) {
        List<Integer> found = new ArrayList<>();
        if (description == null || description.isBlank()) {
            return found;
        }
        String text = westernDigits(description.toLowerCase(Locale.ROOT));
        Matcher matcher = YEARS.matcher(text);
        while (matcher.find()) {
            String around = text.substring(Math.max(0, matcher.start() - NEAR), Math.min(text.length(), matcher.end() + NEAR));
            if (matcher.group().contains("+") || around.contains("experience") || around.contains("خبرة")) {
                String figure = matcher.group(1);
                found.add(WORDS.containsKey(figure) ? WORDS.get(figure) : Integer.valueOf(figure));
            }
        }
        return found;
    }

    /** The smallest figure, 0 when there is none, so "3+ years Java, 1 year of experience with Spring" asks for 1. */
    static int least(String description) {
        return all(description).stream().mapToInt(Integer::intValue).min().orElse(0);
    }

    /** Whether the text asks for a year at most, wherever it names a figure: what a beginner can apply to. */
    static boolean aYearAtMost(String description) {
        List<Integer> years = all(description);
        return !years.isEmpty() && years.stream().allMatch(y -> y <= 1);
    }

    private static String westernDigits(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(c >= '\u0660' && c <= '\u0669' ? (char) ('0' + (c - '\u0660')) : c);
        }
        return out.toString();
    }
}
