package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import com.jobradar.ingestion.infra.http.RobotsCache;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import tools.jackson.databind.JsonNode;

/**
 * Amazon's own careers site, one country at a time (config {@code country}, an ISO 3166 alpha-3 code,
 * default {@code EGY}): {@code GET https://www.amazon.jobs/en/search.json?normalized_country_code[]=EGY}.
 *
 * <p>It is the site's public search, not an API with published terms, so it is read like the public
 * boards: only while {@code robots.txt} allows the address, one request a run, a few runs a day, and the
 * apply link is Amazon's own job page. Most of Amazon's jobs in Egypt are in warehouses and sales, so
 * {@code keywords} keeps the titles that name a wanted role.
 */
public class AmazonJobsConnector implements SourceConnector {

    public static final String TYPE = "amazon";
    private static final String SITE = "https://www.amazon.jobs";
    /** The most the site returns at once; Egypt lists about 70. */
    private static final int LIMIT = 100;
    /** "December  7, 2026": single-digit days are padded with a space, collapsed before parsing. */
    private static final DateTimeFormatter POSTED = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH);

    private final JsonFetch json;
    private final RobotsCache robots;

    public AmazonJobsConnector(JsonFetch json, RobotsCache robots) {
        this.json = json;
        this.robots = robots;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        URI uri = searchUrl(source.config().string("country", "EGY"));
        if (!robots.allows(uri)) {
            throw new SourceFetchException("amazon.jobs' robots.txt does not allow " + uri.getPath());
        }
        List<String> keywords = TextFilters.normalised(source.config().strings("keywords"));
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, uri, source.rateLimitPerMinute()).path("jobs")) {
            RawPosting posting = map(job);
            if (posting != null && TextFilters.anyKeyword(posting.title(), keywords)) {
                postings.add(posting);
            }
        }
        return postings;
    }

    static URI searchUrl(String country) {
        return URI.create(SITE + "/en/search.json?normalized_country_code%5B%5D="
                + GreenhouseConnector.encode(country) + "&result_limit=" + LIMIT + "&sort=recent");
    }

    private static RawPosting map(JsonNode job) {
        String id = JsonText.text(job, "id_icims");
        String title = JsonText.text(job, "title");
        String path = JsonText.text(job, "job_path");
        // Their recruiters' templates are public too: "Template [YEAR Qtr] [EGY Loc] ...".
        if (id == null || title == null || path == null || title.startsWith("Template")) {
            return null;
        }
        return new RawPosting(
                TYPE,
                id,
                "Amazon",
                HtmlText.unescape(title),
                place(job),
                null,
                HtmlText.join("\n\n",
                        HtmlText.plain(JsonText.text(job, "description")),
                        section("Basic qualifications", JsonText.text(job, "basic_qualifications")),
                        section("Preferred qualifications", JsonText.text(job, "preferred_qualifications"))),
                ApplyChannel.WEB,
                SITE + path,
                null,
                posted(JsonText.text(job, "posted_date")),
                JsonText.text(job, "job_schedule_type"));
    }

    /** "Cairo, Egypt", the form the other sources use. */
    private static String place(JsonNode job) {
        String code = JsonText.text(job, "country_code");
        String country = code == null ? null : Locale.of("", twoLetters(code)).getDisplayCountry(Locale.ENGLISH);
        return HtmlText.join(", ", JsonText.text(job, "city"), country);
    }

    private static String twoLetters(String code) {
        for (String iso : Locale.getISOCountries()) {
            if (Locale.of("", iso).getISO3Country().equalsIgnoreCase(code)) {
                return iso;
            }
        }
        return code;
    }

    private static String section(String name, String html) {
        return html == null ? null : name + ":\n" + HtmlText.plain(html);
    }

    private static Instant posted(String date) {
        if (date == null) {
            return null;
        }
        try {
            return LocalDate.parse(date.replaceAll("\\s+", " "), POSTED).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
