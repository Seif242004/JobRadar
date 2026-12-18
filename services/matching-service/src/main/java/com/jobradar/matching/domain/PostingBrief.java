package com.jobradar.matching.domain;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A short plain-text brief of a posting for list cards: the opening of its description, with markup,
 * list marks and the usual headings ("About the job", "Job description") taken out, cut at a word
 * near {@link #MAX} characters. Job sites show the same kind of preview under the title.
 */
public final class PostingBrief {

    /** About two lines on a phone card, three on a wide one. */
    static final int MAX = 220;

    private static final Pattern BLOCKS = Pattern.compile("(?i)<(?=br|/?p\\b|/?li\\b|/?div\\b|/?h[1-6]\\b|/?ul\\b|/?ol\\b)");
    private static final Pattern TAGS = Pattern.compile("<[^>]+>");
    private static final Pattern ENTITIES = Pattern.compile("&(nbsp|amp|quot|#39|apos|lt|gt);");
    private static final Pattern MARKS = Pattern.compile("(?m)^\\s*(?:[#>*\\-•●▪◦–]+|\\d+[.)])\\s*");
    private static final Pattern EMPHASIS = Pattern.compile("[*_`]{1,3}");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    /** Lines that only announce a section; the brief starts after them. */
    private static final List<String> HEADINGS = List.of("about the job", "about the role", "about this role",
            "about the position", "job description", "description", "overview", "role overview", "the role",
            "position summary", "job summary", "summary", "about us", "who we are", "job details", "details");

    private PostingBrief() {
    }

    /** The brief, or null when the description is empty or holds nothing readable. */
    public static String of(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        // Block tags end a line, so list items do not run together once the markup is gone.
        String text = TAGS.matcher(BLOCKS.matcher(description).replaceAll("\n<")).replaceAll(" ");
        text = ENTITIES.matcher(text).replaceAll(m -> switch (m.group(1)) {
            case "amp" -> "&";
            case "quot" -> "\"";
            case "#39", "apos" -> "'";
            case "lt" -> "<";
            case "gt" -> ">";
            default -> " ";
        });
        text = MARKS.matcher(text).replaceAll("");
        text = EMPHASIS.matcher(text).replaceAll("");
        StringBuilder kept = new StringBuilder();
        for (String line : text.split("\\R")) {
            String trimmed = SPACE.matcher(line).replaceAll(" ").strip();
            if (trimmed.isEmpty() || (kept.isEmpty() && isHeading(trimmed))) {
                continue;
            }
            if (!kept.isEmpty()) {
                // A line that ends without a stop reads as a run-on; give it one.
                char last = kept.charAt(kept.length() - 1);
                kept.append(Character.isLetterOrDigit(last) ? ". " : " ");
            }
            kept.append(trimmed);
            if (kept.length() > MAX * 2) {
                break;
            }
        }
        return cut(kept.toString());
    }

    private static boolean isHeading(String line) {
        String plain = line.toLowerCase(Locale.ROOT).replaceAll("[:.!\\s]+$", "").strip();
        return HEADINGS.contains(plain);
    }

    /** Cuts at the last whole word before {@link #MAX}, preferring the end of a sentence. */
    private static String cut(String text) {
        if (text.isBlank()) {
            return null;
        }
        if (text.length() <= MAX) {
            return text;
        }
        String head = text.substring(0, MAX);
        int sentence = Math.max(head.lastIndexOf(". "), Math.max(head.lastIndexOf("! "), head.lastIndexOf("? ")));
        if (sentence >= MAX * 0.6) {
            return head.substring(0, sentence + 1);
        }
        int space = head.lastIndexOf(' ');
        String words = space > 0 ? head.substring(0, space) : head;
        return words.replaceAll("[,;:\\-–(]+$", "") + "…";
    }
}
