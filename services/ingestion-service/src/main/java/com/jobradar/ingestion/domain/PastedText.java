package com.jobradar.ingestion.domain;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what it can from a posting the user pasted (a WhatsApp forward, a LinkedIn post, an e-mail):
 * labelled lines such as "Company: …" or "Location: …", the first line as the title, the first link
 * as the apply URL and a stated deadline. Anything the user typed into the form wins.
 */
public final class PastedText {

    private static final Pattern COMPANY = labelled("company|employer|organi[sz]ation|الشركة|اسم الشركة");
    private static final Pattern TITLE = labelled("job title|title|position|role|المسمى الوظيفي|الوظيفة");
    private static final Pattern LOCATION = labelled("location|city|work location|مكان العمل|الموقع|المكان");
    private static final Pattern DEADLINE = labelled("deadline|apply by|closing date|آخر موعد|اخر موعد");
    private static final Pattern HIRING = Pattern.compile(
            "(?iu)^\\s*(?:we(?:'re| are)\\s+hiring|hiring|urgent(?:ly)?\\s+hiring|مطلوب)\\s*[:!\\-–]?\\s*(.{3,120})$");
    private static final Pattern URL = Pattern.compile("(?i)https?://[^\\s<>\"')\\]]+");
    private static final Pattern ISO_DATE = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b");
    private static final List<String> KNOWN_PLACES = List.of(
            "New Cairo", "Cairo", "Giza", "Alexandria", "6th of October", "Sheikh Zayed", "Smart Village", "Maadi",
            "Nasr City", "Heliopolis", "Mansoura", "Tanta", "Assiut", "Dubai", "Abu Dhabi", "Riyadh", "Jeddah", "Doha",
            "Amman", "Remote", "القاهرة", "الجيزة", "الإسكندرية", "عن بعد");

    /** What was read; the title is never null. */
    public record Parsed(String title, String companyName, String location, String applyUrl, Instant deadline) {}

    private PastedText() {}

    public static Optional<Parsed> parse(String text, String companyName, String title, String applyUrl) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String resolvedTitle = firstNonBlank(title, group(TITLE, text), hiringLine(text), firstLine(text));
        if (resolvedTitle == null) {
            return Optional.empty();
        }
        String location = firstNonBlank(group(LOCATION, text), knownPlace(text));
        String deadlineText = group(DEADLINE, text);
        Instant deadline = null;
        if (deadlineText != null) {
            Matcher iso = ISO_DATE.matcher(deadlineText);
            deadline = iso.find() ? HtmlText.instant(iso.group(1)) : HtmlText.instant(deadlineText);
        }
        Matcher url = URL.matcher(text);
        String link = firstNonBlank(applyUrl, url.find() ? url.group().replaceAll("[.,;:!?]+$", "") : null);
        return Optional.of(new Parsed(resolvedTitle, firstNonBlank(companyName, group(COMPANY, text)), location, link, deadline));
    }

    private static Pattern labelled(String labels) {
        return Pattern.compile("(?imu)^\\s*[*•\\-]?\\s*(?:" + labels + ")\\s*[:：\\-–]\\s*(.{2,150})$");
    }

    private static String group(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? clean(matcher.group(1)) : null;
    }

    private static String hiringLine(String text) {
        for (String line : text.split("\\R")) {
            Matcher matcher = HIRING.matcher(line);
            if (matcher.matches()) {
                return clean(matcher.group(1));
            }
        }
        return null;
    }

    /** The first line that reads like a title: not a link, not a greeting, not too long. */
    private static String firstLine(String text) {
        for (String line : text.split("\\R")) {
            String cleaned = clean(line);
            if (cleaned == null || cleaned.length() > 120 || URL.matcher(cleaned).find()
                    || cleaned.toLowerCase(Locale.ROOT).matches("^(hi|hello|dear|greetings|السلام عليكم).*")) {
                continue;
            }
            return cleaned;
        }
        return null;
    }

    private static String knownPlace(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String place : KNOWN_PLACES) {
            if (lower.contains(place.toLowerCase(Locale.ROOT))) {
                return place;
            }
        }
        return null;
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replaceAll("[*_#\\u2022]+", " ").replaceAll("\\s+", " ").strip();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.strip();
            }
        }
        return null;
    }
}
