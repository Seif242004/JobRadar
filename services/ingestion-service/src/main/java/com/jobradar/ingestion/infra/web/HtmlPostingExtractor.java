package com.jobradar.ingestion.infra.web;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.infra.http.JsonText;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a posting out of a public job page. The page's own schema.org {@code JobPosting} data
 * (JSON-LD, or the same fields as microdata) is preferred, because that is what the employer publishes
 * for search engines; failing that, the page title and its main visible text minus scripts, styles and
 * navigation.
 */
public final class HtmlPostingExtractor {

    /** What a page says about the job; any field but the title may be null. */
    public record Extracted(String title, String companyName, String location, RemotePolicy remotePolicy,
            String description, Instant postedAt, Instant deadline, String employmentType) {

        Extracted describedBy(String text) {
            return new Extracted(title, companyName, location, remotePolicy, text, postedAt, deadline, employmentType);
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_TITLE = 200;
    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");
    private static final Pattern COUNTRY_CODE = Pattern.compile(", [A-Z]{2}$");
    private static final DateTimeFormatter JAVA_DATE =
            DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss zzz yyyy", Locale.ENGLISH);

    private HtmlPostingExtractor() {}

    public static Optional<Extracted> extract(String html) {
        if (html == null || html.isBlank()) {
            return Optional.empty();
        }
        Document doc = Jsoup.parse(html);
        Optional<Extracted> structured = fromJsonLd(doc);
        if (structured.isPresent()) {
            // Some sites publish the title and the place this way, and the text only on the page.
            return structured.get().description() != null ? structured
                    : structured.map(job -> job.describedBy(visibleText(doc)));
        }
        return fromMicrodata(doc).or(() -> fromPage(doc));
    }

    private static Optional<Extracted> fromJsonLd(Document doc) {
        for (Element script : doc.select("script[type=application/ld+json]")) {
            try {
                JsonNode job = findJobPosting(JSON.readTree(script.data().strip()));
                if (job != null && JsonText.text(job, "title") != null) {
                    return Optional.of(toExtracted(job, doc));
                }
            } catch (RuntimeException e) {
                // Malformed JSON-LD is common; try the next block.
            }
        }
        return Optional.empty();
    }

    /**
     * {@code itemprop} attributes, the older form of the same data; SAP SuccessFactors career sites use it.
     * Their {@code validThrough} is left out: it moves on every day a job stays open, so it is no deadline.
     */
    private static Optional<Extracted> fromMicrodata(Document doc) {
        Element job = doc.selectFirst("[itemtype~=(?i)^https?://schema\\.org/JobPosting/?$]");
        String title = job == null ? null : itemprop(job, "title");
        Element description = job == null ? null : job.selectFirst("[itemprop=description]");
        if (title == null || description == null) {
            return Optional.empty();
        }
        doc.outputSettings().prettyPrint(false); // its own line breaks would add to the page's
        return Optional.of(new Extracted(clean(title), itemprop(job, "hiringOrganization"),
                withCountryName(itemprop(job, "streetAddress")), null, HtmlText.plain(description.html()),
                posted(itemprop(job, "datePosted")), null, itemprop(job, "employmentType")));
    }

    private static String itemprop(Element job, String name) {
        Element element = job.selectFirst("[itemprop=" + name + "]");
        return element == null ? null
                : HtmlText.blankToNull(element.hasAttr("content") ? element.attr("content") : element.text());
    }

    /** "Cairo, EG" is how these sites write a place: spelled out, "Cairo, Egypt" matches the other sources. */
    private static String withCountryName(String place) {
        if (place == null || !COUNTRY_CODE.matcher(place).find()) {
            return place;
        }
        int comma = place.lastIndexOf(',');
        return place.substring(0, comma + 2)
                + Locale.of("", place.substring(comma + 2)).getDisplayCountry(Locale.ENGLISH);
    }

    /** An ISO date, or "Thu Dec 10 02:00:00 UTC 2026", which these sites print. */
    private static Instant posted(String value) {
        Instant iso = HtmlText.instant(value);
        if (iso != null || value == null) {
            return iso;
        }
        try {
            return ZonedDateTime.parse(value, JAVA_DATE).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Finds a JobPosting anywhere in the JSON: a single object, an array or an {@code @graph}. */
    static JsonNode findJobPosting(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                JsonNode found = findJobPosting(item);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }
        if (!node.isObject()) {
            return null;
        }
        JsonNode type = node.path("@type");
        boolean job = type.isString() ? type.asString().equals("JobPosting")
                : type.isArray() && type.toString().contains("\"JobPosting\"");
        return job ? node : findJobPosting(node.get("@graph"));
    }

    private static Extracted toExtracted(JsonNode job, Document doc) {
        String descriptionHtml = JsonText.text(job, "description");
        String description = null;
        if (descriptionHtml != null) {
            // The field holds HTML, sometimes escaped twice.
            String unescaped = HtmlText.unescape(descriptionHtml);
            description = HtmlText.plain(unescaped.contains("<") ? unescaped : descriptionHtml);
        }
        JsonNode organization = job.path("hiringOrganization");
        String company = organization.isString() ? HtmlText.blankToNull(organization.asString())
                : JsonText.text(organization, "name");
        if (company == null) {
            company = meta(doc, "og:site_name");
        }
        boolean telecommute = job.path("jobLocationType").asString("").toUpperCase(java.util.Locale.ROOT)
                .contains("TELECOMMUTE");
        return new Extracted(
                clean(HtmlText.unescape(JsonText.text(job, "title"))),
                company,
                location(job.path("jobLocation")),
                telecommute ? RemotePolicy.REMOTE : null,
                description,
                HtmlText.instant(JsonText.text(job, "datePosted")),
                HtmlText.instant(JsonText.text(job, "validThrough")),
                employmentType(job.path("employmentType")));
    }

    private static String location(JsonNode jobLocation) {
        List<String> places = new ArrayList<>();
        for (JsonNode place : jobLocation.isArray() ? jobLocation : List.of(jobLocation)) {
            JsonNode address = place.path("address");
            if (address.isString()) {
                places.add(address.asString().strip());
                continue;
            }
            JsonNode country = address.path("addressCountry");
            String countryName = country.isObject() ? JsonText.text(country, "name") : JsonText.text(address, "addressCountry");
            if (countryName != null && COUNTRY.matcher(countryName).matches()) {
                countryName = Locale.of("", countryName).getDisplayCountry(Locale.ENGLISH);
            }
            String joined = HtmlText.join(", ", JsonText.text(address, "addressLocality"),
                    JsonText.text(address, "addressRegion"), countryName);
            if (joined != null && !places.contains(joined)) {
                places.add(joined);
            }
        }
        return places.isEmpty() ? null : String.join("; ", places);
    }

    private static String employmentType(JsonNode node) {
        if (node.isArray()) {
            return node.isEmpty() ? null : node.get(0).asString(null);
        }
        return node.isString() ? HtmlText.blankToNull(node.asString()) : null;
    }

    private static Optional<Extracted> fromPage(Document doc) {
        String title = firstNonBlank(meta(doc, "og:title"), text(doc.selectFirst("h1")), doc.title());
        if (title == null) {
            return Optional.empty();
        }
        String company = meta(doc, "og:site_name");
        return Optional.of(new Extracted(clean(title), company, null, null, visibleText(doc), null, null, null));
    }

    /** The page's main text; takes scripts, menus and forms out of {@code doc}, so it comes last. */
    private static String visibleText(Document doc) {
        doc.select("script, style, noscript, nav, header, footer, form, svg, iframe, template").remove();
        Element main = doc.selectFirst("main, article, [role=main]");
        Element body = main != null ? main : doc.body();
        return body == null ? null : HtmlText.plain(body.html());
    }

    private static String meta(Document doc, String property) {
        Element element = doc.selectFirst("meta[property=" + property + "], meta[name=" + property + "]");
        return element == null ? null : HtmlText.blankToNull(element.attr("content"));
    }

    private static String text(Element element) {
        return element == null ? null : HtmlText.blankToNull(element.text());
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String clean(String title) {
        if (title == null) {
            return null;
        }
        String single = title.replaceAll("\\s+", " ").strip();
        return single.length() > MAX_TITLE ? single.substring(0, MAX_TITLE) : single;
    }
}
