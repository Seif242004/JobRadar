package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Google for Jobs results through the JSearch API (OpenWeb Ninja, sold on RapidAPI). Google
 * indexes the postings that LinkedIn, Indeed, Bayt, Wuzzuf and company sites publish, so this is
 * the licensed way to see LinkedIn jobs without touching LinkedIn.
 *
 * <p>{@code GET https://jsearch.p.rapidapi.com/search-v2?query=...&num_pages=1&country=eg&language=en&date_posted=week}
 * with the free key ({@code JSEARCH_API_KEY}; the free plan is 200 requests a month, no card). JSearch
 * retired {@code /search} in late 2026 (it now answers 404); {@code /search-v2} has no {@code page}
 * parameter and pages with the {@code cursor} it returns. Each source is one query (config
 * {@code query}, {@code country}, {@code language} (default {@code en}), {@code datePosted}, {@code pages}, optional {@code employmentTypes});
 * a run costs one request per page. Without a key the source reports itself as not configured and
 * does not run.
 *
 * <p>The apply link is the employer's own when JSearch marks one as direct, so applying skips the
 * job board where it can.
 */
public class JSearchConnector implements SourceConnector {

    public static final String TYPE = "jsearch";

    private final JsonFetch json;
    private final String apiKey;
    private final String baseUrl;
    private final String host;

    public JSearchConnector(JsonFetch json, String apiKey, String baseUrl) {
        this.json = json;
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://jsearch.p.rapidapi.com" : baseUrl.strip();
        this.host = URI.create(this.baseUrl).getHost();
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean configured() {
        return !apiKey.isEmpty();
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        List<RawPosting> postings = new ArrayList<>();
        if (!configured()) {
            return postings;
        }
        String query = source.config().require("query");
        String country = source.config().string("country", "eg");
        // English results: with no language Google answers in the country's own language, so Egypt
        // came back with Arabic locations such as "عبر LinkedIn • القاهرة" ("via LinkedIn · Cairo").
        String language = source.config().string("language", "en");
        String datePosted = source.config().string("datePosted", "week");
        int pages = Math.max(1, Math.min(3, source.config().integer("pages", 1)));
        // Optional: INTERN, PARTTIME, FULLTIME or CONTRACTOR, comma-separated (student searches use INTERN,PARTTIME).
        String types = source.config().string("employmentTypes", "").replace(" ", "");
        String cursor = null;
        for (int page = 1; page <= pages; page++) {
            URI uri = URI.create(baseUrl + "/search-v2?query=" + encode(query) + "&num_pages=1&country="
                    + encode(country) + "&language=" + encode(language) + "&date_posted=" + encode(datePosted)
                    + (types.isEmpty() ? "" : "&employment_types=" + encode(types))
                    + (cursor == null ? "" : "&cursor=" + encode(cursor)));
            JsonNode data = json.get(TYPE, uri, Map.of("X-RapidAPI-Key", apiKey, "X-RapidAPI-Host", host),
                    source.rateLimitPerMinute()).path("data");
            JsonNode jobs = jobs(data);
            for (JsonNode job : jobs) {
                toPosting(job).ifPresent(postings::add);
            }
            cursor = JsonText.text(data, "cursor");
            if (jobs.size() < 10 || cursor == null) {
                break;
            }
        }
        return postings;
    }

    /** {@code data} is the job list itself in the old shape, and {@code {jobs, cursor}} in the v2 one. */
    static JsonNode jobs(JsonNode data) {
        return data.isArray() ? data : data.path("jobs");
    }

    static java.util.Optional<RawPosting> toPosting(JsonNode job) {
        String id = JsonText.text(job, "job_id");
        String title = JsonText.text(job, "job_title");
        if (id == null || title == null) {
            return java.util.Optional.empty();
        }
        String location = JsonText.text(job, "job_location");
        if (location == null) {
            location = HtmlText.join(", ", JsonText.text(job, "job_city"), JsonText.text(job, "job_state"),
                    JsonText.text(job, "job_country"));
        }
        String publisher = JsonText.text(job, "job_publisher");
        String description = JsonText.text(job, "job_description");
        if (description != null && publisher != null) {
            description = description + "\n\nFound on " + publisher + " via Google for Jobs.";
        }
        return java.util.Optional.of(new RawPosting(
                TYPE,
                id,
                JsonText.text(job, "employer_name"),
                title,
                location,
                job.path("job_is_remote").asBoolean(false) ? RemotePolicy.REMOTE : null,
                description,
                ApplyChannel.WEB,
                applyLink(job),
                null,
                HtmlText.instant(JsonText.text(job, "job_posted_at_datetime_utc")),
                JsonText.text(job, "job_employment_type")));
    }

    /** The employer's own apply link when one is marked direct, else the first link JSearch gives. */
    private static String applyLink(JsonNode job) {
        for (JsonNode option : job.path("apply_options")) {
            if (option.path("is_direct").asBoolean(false) && JsonText.text(option, "apply_link") != null) {
                return JsonText.text(option, "apply_link");
            }
        }
        return JsonText.text(job, "job_apply_link");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
