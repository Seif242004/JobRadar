package com.jobradar.ingestion.infra.web;

import com.jobradar.ingestion.application.port.CompanySite;
import com.jobradar.ingestion.domain.ContactEmails;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Reads what a company's home page says about the company: its name and its own one-line
 * description, from the tags sites write for search engines and link previews, and the addresses
 * it publishes for applicants. Nothing is guessed: a page without those tags gives nulls.
 */
public final class CompanySiteExtractor {

    /** Long enough for a sentence or two, short enough to quote in a prompt. */
    static final int MAX_DESCRIPTION = 300;
    static final int MAX_NAME = 60;
    /** A paragraph used as the description when the page has no description tag. */
    private static final int MIN_PARAGRAPH = 60;
    private static final int MAX_PARAGRAPH = 400;
    private static final Set<String> GENERIC_TITLES = Set.of("home", "homepage", "home page", "welcome", "index");

    private CompanySiteExtractor() {}

    public static CompanySite extract(String url, String html) {
        Document doc = Jsoup.parse(html == null ? "" : html, url);
        return new CompanySite(url, name(doc), description(doc), ContactEmails.inHtml(html));
    }

    static String name(Document doc) {
        String site = meta(doc, "meta[property=og:site_name]");
        if (site != null) {
            return cut(site, MAX_NAME);
        }
        String title = clean(doc.title());
        if (title == null) {
            return null;
        }
        // "Acme | Software for clinics" or "Home - Acme": the shortest part that is not "Home".
        return Arrays.stream(title.split("\\s+[|\\-–—:·]\\s+"))
                .map(String::strip)
                .filter(part -> !part.isEmpty() && !GENERIC_TITLES.contains(part.toLowerCase(Locale.ROOT)))
                .min(Comparator.comparingInt(String::length))
                .map(part -> cut(part, MAX_NAME))
                .orElse(null);
    }

    static String description(Document doc) {
        for (String query : List.of("meta[name=description]", "meta[property=og:description]",
                "meta[name=twitter:description]")) {
            String value = meta(doc, query);
            if (value != null) {
                return cut(value, MAX_DESCRIPTION);
            }
        }
        for (Element p : doc.select("main p, body p")) {
            String text = clean(p.text());
            if (text != null && text.length() >= MIN_PARAGRAPH && text.length() <= MAX_PARAGRAPH) {
                return cut(text, MAX_DESCRIPTION);
            }
        }
        return null;
    }

    private static String meta(Document doc, String query) {
        Element el = doc.selectFirst(query);
        return el == null ? null : clean(el.attr("content"));
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String text = value.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        return text.isEmpty() ? null : text;
    }

    /** Cuts at a word boundary, so a quoted description never ends mid-word. */
    static String cut(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        int space = text.lastIndexOf(' ', max - 1);
        return (space > max / 2 ? text.substring(0, space) : text.substring(0, max - 1)).strip() + "…";
    }
}
