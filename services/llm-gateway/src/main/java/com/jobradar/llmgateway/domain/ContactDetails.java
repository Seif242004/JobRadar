package com.jobradar.llmgateway.domain;

import java.util.regex.Pattern;

/**
 * Takes contact details out of a text before it leaves for an AI provider: email addresses, phone numbers and links
 * to a person's own page (LinkedIn, GitHub, GitLab, Behance). No prompt needs them, and a provider may log what it
 * receives. Every provider call goes through the gateway, so this one place covers CV lines, job postings and what
 * people type to the Copilot.
 *
 * <p>It works by shape, so it can't know a name or a street address: callers leave those out themselves.
 */
public final class ContactDetails {

    /** What stands where a detail was. Callers refuse an answer that repeats it. */
    public static final String HIDDEN = "[contact hidden]";

    private static final Pattern EMAIL = Pattern.compile(
            "(?:mailto:)?[\\p{L}\\p{N}._%+-]{1,64}@[\\p{L}\\p{N}-]{1,63}(?:\\.[\\p{L}\\p{N}-]{1,63}){1,5}",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PROFILE = Pattern.compile(
            "(?:https?://)?(?:[a-z0-9-]{1,30}\\.)?(?:linkedin\\.com/(?:in|pub)|github\\.com|gitlab\\.com|behance\\.net)/"
                    + "[^\\s\"'<>()\\[\\]{},;|\\\\]+"
                    + "|(?:https?://)?[a-z0-9-]{1,39}\\.github\\.io(?:/[^\\s\"'<>()\\[\\]{},;|\\\\]*)?",
            Pattern.CASE_INSENSITIVE);

    /**
     * An international number (+20 10 …, 0020 …) or an Egyptian mobile (010 …). A plain long number is left alone,
     * because in a CV it is more often a result ("1200000 rows") than a phone. Digits next to a letter, a slash or a
     * dash are part of an ID.
     */
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\p{L}\\p{N}_/=+.-])(?:"
                    + "\\+\\p{Nd}{1,3}(?:[ .()-]{0,2}\\p{Nd}){7,12}"
                    + "|\\(\\+?\\p{Nd}{1,3}\\)(?:[ .()-]{0,2}\\p{Nd}){8,12}"
                    + "|00[1-9](?:[ -]?\\p{Nd}){8,13}"
                    + "|[0٠][1١][0125٠١٢٥](?:[ .-]?\\p{Nd}){8}"
                    + ")(?![\\p{L}\\p{N}_])");

    private ContactDetails() {}

    /** The text with every detail replaced by {@link #HIDDEN}; the same text when it holds none. */
    public static String hide(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = text;
        // The cheap look first: most texts hold none, and postings are long.
        if (out.indexOf('@') >= 0) {
            out = EMAIL.matcher(out).replaceAll(HIDDEN);
        }
        if (out.indexOf('.') >= 0 && out.indexOf('/') >= 0 || out.contains(".io")) {
            out = PROFILE.matcher(out).replaceAll(HIDDEN);
        }
        return PHONE.matcher(out).replaceAll(HIDDEN);
    }
}
