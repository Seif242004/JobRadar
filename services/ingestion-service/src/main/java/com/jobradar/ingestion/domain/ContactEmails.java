package com.jobradar.ingestion.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The e-mail addresses a posting or a careers page publishes for applicants: every address in the
 * text and in {@code mailto:} links, minus no-reply, support and placeholder addresses, with the
 * recruiting ones (jobs@, careers@, hr@…) first.
 */
public final class ContactEmails {

    /** At most this many addresses are kept; a page listing more is a directory, not a contact. */
    public static final int MAX = 5;

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+'-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");
    private static final Pattern MAILTO = Pattern.compile("mailto:([^\"'?&<>\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IGNORED_LOCAL = Pattern.compile(
            "(?:no-?reply|do-?not-?reply|support|privacy|abuse|unsubscribe|postmaster|webmaster|legal|dpo|gdpr|press|media)",
            Pattern.CASE_INSENSITIVE);
    /** Domains used as placeholders in templates ("name@example.com", "you@yourcompany.com"). */
    private static final Pattern PLACEHOLDER_DOMAIN = Pattern.compile(
            "(?:^|\\.)(?:example\\.(?:com|org|net)|domain\\.com|email\\.com|yourcompany\\.com|company\\.com|test\\.com|sentry\\.io)$");
    private static final Pattern RECRUITING_LOCAL = Pattern.compile(
            "jobs?|careers?|hr|recruit|talent|hiring|people|intern|apply|cv|resume|vacanc|توظيف", Pattern.CASE_INSENSITIVE);
    private static final Pattern FILE_SUFFIX = Pattern.compile("\\.(png|jpe?g|gif|svg|webp|css|js)$");

    private ContactEmails() {}

    /** Addresses written in plain text, such as a posting's description. */
    public static List<String> inText(String text) {
        return ranked(collect(text, EMAIL, 0));
    }

    /** Addresses on a web page, from its {@code mailto:} links and its text. */
    public static List<String> inHtml(String html) {
        Set<String> found = new LinkedHashSet<>(collect(html, MAILTO, 1));
        found.addAll(collect(html, EMAIL, 0));
        return ranked(found);
    }

    private static Set<String> collect(String text, Pattern pattern, int group) {
        Set<String> found = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return found;
        }
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            String address = decode(m.group(group)).toLowerCase(Locale.ROOT);
            if (usable(address)) {
                found.add(address);
            }
        }
        return found;
    }

    static boolean usable(String address) {
        if (!EMAIL.matcher(address).matches() || FILE_SUFFIX.matcher(address).find()) {
            return false;
        }
        int at = address.indexOf('@');
        return !IGNORED_LOCAL.matcher(address.substring(0, at)).find()
                && !PLACEHOLDER_DOMAIN.matcher(address.substring(at + 1)).find();
    }

    private static String decode(String value) {
        return value.replace("%40", "@").replace("&#64;", "@").strip();
    }

    private static List<String> ranked(Set<String> found) {
        List<String> out = new ArrayList<>(found);
        // Stable sort: recruiting addresses first, otherwise the order the page gives them.
        out.sort(Comparator.comparingInt(a -> RECRUITING_LOCAL.matcher(a.substring(0, a.indexOf('@'))).find() ? 0 : 1));
        return out.size() > MAX ? List.copyOf(out.subList(0, MAX)) : List.copyOf(out);
    }
}
