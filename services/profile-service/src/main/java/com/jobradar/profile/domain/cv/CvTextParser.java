package com.jobradar.profile.domain.cv;

import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.Link;
import com.jobradar.profile.domain.LinkLabels;
import com.jobradar.profile.domain.Texts;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the plain text of a CV (as a PDF text extractor produces it) into header fields and candidate
 * bullets.
 *
 * <p>The approach is a small line-oriented state machine, because CVs are laid out as lines:
 * <ol>
 *   <li>Lines before the first recognised heading are the header: name, contacts, links.</li>
 *   <li>A heading ({@link SectionHeadings}) switches the current section.</li>
 *   <li>Inside a section, a line starting with a bullet marker (•, -, ▪, "1." …) opens a bullet.</li>
 *   <li>A line without a marker either continues the open bullet (the PDF wrapped it) or is a group
 *       heading such as "Acme Corp — Backend Intern  Jun 2024 – Aug 2024". Wrapped lines start in
 *       lower case, follow a dangling comma or "and", or follow a line long enough to have wrapped;
 *       group headings carry date ranges or separators.</li>
 *   <li>Skills, awards and languages are usually one item per line, so every line there is an item.</li>
 * </ol>
 * It is heuristic by nature, which is why everything it produces is a draft the user confirms.
 */
public final class CvTextParser {

    /** A line at least this long probably filled the column, so the next line may be its continuation. */
    static final int WRAP_THRESHOLD = 60;

    private static final int MIN_BULLET_LETTERS = 3;
    private static final int MAX_GROUP_PART_LENGTH = 90;
    private static final int HEADER_SCAN_LINES = 10;

    private static final Pattern MARKER = Pattern.compile(
            "^(?:[\u2022\u00B7\u25AA\u25A0\u25CF\u25E6\u2023\u25BA\u25B8\u2713\u2714\u27A2\u27A4\u25CB\uF0B7]\\s*"
                    + "|[-*\u2013\u2014]\\s+|\\(?\\d{1,2}[.)]\\s+)(.+)$");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w+])(\\+?\\d[\\d ().-]{6,}\\d)(?!\\w)");
    private static final Pattern YEAR_RANGE = Pattern.compile("^(19|20)\\d{2}\\s*[-.]\\s*(19|20)\\d{2}$");
    private static final Pattern LINK = Pattern.compile(
            "(?i)(?<![\\w@./])((?:https?://)?(?:www\\.)?(?:(?:[a-z]{2,3}\\.)?linkedin\\.com|github\\.com|gitlab\\.com"
                    + "|bitbucket\\.org|behance\\.net|dribbble\\.com|medium\\.com|kaggle\\.com|leetcode\\.com"
                    + "|stackoverflow\\.com)/[^\\s|,;]+|https?://[^\\s|,;]+|www\\.[^\\s|,;]+)");
    private static final String MONTH = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?";
    private static final String DATE = "(?:(?:" + MONTH + "\\s+)?(?:19|20)\\d{2}|(?:0?[1-9]|1[0-2])/(?:19|20)\\d{2})";
    private static final Pattern DATE_RANGE = Pattern.compile(
            "(?i)\\(?" + DATE + "\\s*(?:-|\u2013|\u2014|to|until)\\s*(?:" + DATE + "|present|current|now|today)\\)?");
    private static final Pattern TRAILING_DATE = Pattern.compile("(?i)[,(]?\\s*(?:" + MONTH + "\\s+)?(?:19|20)\\d{2}\\s*\\)?$");
    private static final Pattern PAGE_ARTIFACT = Pattern.compile("(?i)^(page\\s*)?\\d{1,3}(\\s*(/|of)\\s*\\d{1,3})?$");
    private static final Pattern GROUP_SEPARATOR = Pattern.compile("\\s[|\u2014\u2013@\u00B7]\\s|\\sat\\s+\\p{Lu}");
    private static final Pattern DANGLING_END = Pattern.compile(
            "(?i)(?:[,;:/&(\u2013-]|\\b(?:and|or|with|to|of|for|in|on|the|a|an|using|via|by))$");

    public ParsedCv parse(String text) {
        return new Run().parse(text == null ? "" : text);
    }

    /** One parse; holds the mutable state of the line state machine. */
    private static final class Run {

        private final List<String> headerLines = new ArrayList<>();
        private final List<ParsedCv.Bullet> bullets = new ArrayList<>();
        private final List<String> languages = new ArrayList<>();

        private HeadingKind kind;
        private BulletSection section;
        private final List<String> groupParts = new ArrayList<>();
        private int groupBlockLines;
        private boolean groupHadBullets = true;
        private StringBuilder openBullet;
        private String previousLine = "";

        ParsedCv parse(String text) {
            for (String raw : text.split("\\R")) {
                accept(Texts.collapse(raw));
            }
            closeBullet();
            closeGroup();
            return new ParsedCv(header(), bullets);
        }

        private void accept(String line) {
            if (line.isEmpty()) {
                // A blank line ends a wrapped bullet and a group heading block.
                closeBullet();
                groupBlockLines = 0;
                previousLine = "";
                return;
            }
            if (PAGE_ARTIFACT.matcher(line).matches()) {
                return;
            }
            Optional<HeadingKind> heading = SectionHeadings.match(line);
            if (heading.isPresent()) {
                closeBullet();
                closeGroup();
                kind = heading.get();
                section = kind instanceof HeadingKind.Section s ? s.section() : null;
                groupParts.clear();
                groupBlockLines = 0;
                previousLine = line;
                return;
            }
            switch (kind) {
                case null -> headerLines.add(line);
                case HeadingKind.Skip skip -> { }
                case HeadingKind.Languages languagesHeading -> languages.addAll(splitList(stripMarker(line)));
                case HeadingKind.Section s -> sectionLine(line);
            }
            previousLine = line;
        }

        private void sectionLine(String line) {
            Matcher marker = MARKER.matcher(line);
            if (marker.matches()) {
                closeBullet();
                openBullet = new StringBuilder(marker.group(1).strip());
                groupBlockLines = 0;
                return;
            }
            if (openBullet != null && isContinuation(line)) {
                append(line);
                return;
            }
            closeBullet();
            if (oneItemPerLine(section)) {
                openBullet = new StringBuilder(line);
                return;
            }
            groupLine(line);
        }

        /** A line without a marker that is not a continuation: part of a group heading, or a paragraph. */
        private void groupLine(String line) {
            boolean paragraph = line.length() > MAX_GROUP_PART_LENGTH || (line.endsWith(".") && line.length() > 50);
            if (groupBlockLines >= 2 || paragraph) {
                // Two heading lines already (company, role): a long line after them is a bullet without
                // a marker; a short one is usually the location, which a CV line does not need.
                if (line.length() >= 50) {
                    openBullet = new StringBuilder(line);
                    groupBlockLines = 0;
                }
                return;
            }
            if (groupBlockLines == 0) {
                closeGroup();
                groupParts.clear();
                groupHadBullets = false;
            }
            String part = cleanGroupPart(line);
            if (!part.isEmpty()) {
                groupParts.add(part);
            }
            groupBlockLines++;
        }

        private boolean isContinuation(String line) {
            String open = openBullet.toString();
            char first = line.charAt(0);
            if (Character.isLowerCase(first) || "(&,;:)/+".indexOf(first) >= 0) {
                return true;
            }
            if (DANGLING_END.matcher(open).find()) {
                return true;
            }
            if (looksLikeGroupHeading(line)) {
                return false;
            }
            return previousLine.length() >= WRAP_THRESHOLD && !endsSentence(open);
        }

        private void append(String line) {
            boolean hyphenated = openBullet.length() > 0 && openBullet.charAt(openBullet.length() - 1) == '-';
            if (!hyphenated) {
                openBullet.append(' ');
            }
            openBullet.append(line);
        }

        private void closeBullet() {
            if (openBullet == null) {
                return;
            }
            String text = Texts.collapse(openBullet.toString());
            openBullet = null;
            if (section != null && letters(text) >= MIN_BULLET_LETTERS) {
                bullets.add(new ParsedCv.Bullet(section, currentGroup(), text));
                groupHadBullets = true;
            }
        }

        /** An education entry with no bullets under it is still worth keeping: the degree is the item. */
        private void closeGroup() {
            if (!groupHadBullets && section == BulletSection.EDUCATION && !groupParts.isEmpty()) {
                String group = currentGroup();
                bullets.add(new ParsedCv.Bullet(section, group, group));
            }
            groupHadBullets = true;
        }

        private String currentGroup() {
            if (oneItemPerLine(section) || groupParts.isEmpty()) {
                return null;
            }
            return String.join(" \u2014 ", groupParts);
        }

        private ParsedCv.Header header() {
            List<String> scan = headerLines.size() > HEADER_SCAN_LINES
                    ? headerLines.subList(0, HEADER_SCAN_LINES) : headerLines;
            String headerText = String.join("\n", scan);
            String email = firstMatch(EMAIL, headerText)
                    .or(() -> firstMatch(EMAIL, String.join("\n", headerLines))).orElse(null);
            String phone = findPhone(headerText);
            List<Link> links = findLinks(headerText);
            String name = findName(scan);
            String location = findLocation(scan, name);
            return new ParsedCv.Header(name, email, phone, location, links, Texts.cleanList(languages));
        }
    }

    // --- header helpers -------------------------------------------------------------------------

    private static Optional<String> firstMatch(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? Optional.of(m.group()) : Optional.empty();
    }

    private static String findPhone(String headerText) {
        Matcher m = PHONE.matcher(EMAIL.matcher(headerText).replaceAll(" "));
        while (m.find()) {
            String candidate = m.group(1).strip();
            long digits = candidate.chars().filter(Character::isDigit).count();
            if (digits >= 8 && digits <= 15 && !YEAR_RANGE.matcher(candidate).matches()) {
                return candidate;
            }
        }
        return null;
    }

    private static List<Link> findLinks(String headerText) {
        Map<String, Link> links = new LinkedHashMap<>();
        Matcher m = LINK.matcher(EMAIL.matcher(headerText).replaceAll(" "));
        while (m.find()) {
            String raw = m.group(1).replaceAll("[.)\\]]+$", "");
            String url = raw.toLowerCase(Locale.ROOT).startsWith("http") ? raw : "https://" + raw;
            links.putIfAbsent(url.toLowerCase(Locale.ROOT).replaceAll("/+$", ""), new Link(LinkLabels.forUrl(url), url));
        }
        return List.copyOf(links.values());
    }

    /** The first short line of words only: names have no digits, no @ and no links. */
    private static String findName(List<String> headerLines) {
        for (String line : headerLines.subList(0, Math.min(5, headerLines.size()))) {
            if (line.length() > 60 || line.matches(".*[\\d@|/:].*") || LINK.matcher(line).find()) {
                continue;
            }
            String[] words = line.split(" ");
            boolean wordsOnly = java.util.Arrays.stream(words).allMatch(w -> !w.isEmpty() && Character.isLetter(w.charAt(0)));
            if (words.length >= 2 && words.length <= 5 && wordsOnly) {
                return line;
            }
        }
        return null;
    }

    /** "Cairo, Egypt" in a contact line such as "Cairo, Egypt | +20 100 … | you@example.com". */
    private static String findLocation(List<String> headerLines, String name) {
        for (String line : headerLines) {
            for (String segment : line.split("\\s*[|\u2022\u00B7]\\s*")) {
                String s = segment.strip();
                if (!s.equals(name) && s.contains(",") && s.length() <= 40
                        && s.matches("[\\p{L} ,.'-]+") && !LINK.matcher(s).find()) {
                    return s;
                }
            }
        }
        return null;
    }

    // --- line classification helpers ------------------------------------------------------------

    private static boolean oneItemPerLine(BulletSection section) {
        return section == BulletSection.SKILL || section == BulletSection.AWARD;
    }

    private static boolean looksLikeGroupHeading(String line) {
        return DATE_RANGE.matcher(line).find() || GROUP_SEPARATOR.matcher(line).find();
    }

    private static boolean endsSentence(String text) {
        return text.endsWith(".") || text.endsWith("!") || text.endsWith("?");
    }

    private static String cleanGroupPart(String line) {
        String cleaned = DATE_RANGE.matcher(line).replaceAll(" ");
        cleaned = TRAILING_DATE.matcher(cleaned.strip()).replaceAll("");
        cleaned = cleaned.replaceAll("\\s+\\|\\s+", " \u2014 ");
        cleaned = cleaned.replaceAll("^[\\s|,\u2013\u2014-]+|[\\s|,\u2013\u2014-]+$", "");
        return Texts.collapse(cleaned);
    }

    private static String stripMarker(String line) {
        Matcher m = MARKER.matcher(line);
        String body = m.matches() ? m.group(1) : line;
        return body.replaceFirst("(?i)^languages?\\s*:\\s*", "");
    }

    private static List<String> splitList(String line) {
        List<String> items = new ArrayList<>();
        for (String part : line.split("\\s*[,;\u2022|\u00B7]\\s*")) {
            if (!part.isBlank()) {
                items.add(part.strip());
            }
        }
        return items;
    }

    private static long letters(String text) {
        return text.chars().filter(Character::isLetter).count();
    }
}
