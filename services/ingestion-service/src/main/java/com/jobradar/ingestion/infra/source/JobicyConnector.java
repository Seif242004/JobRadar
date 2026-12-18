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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Jobicy's public remote-jobs API: {@code GET https://jobicy.com/api/jobs?count=N&geo=G&industry=I}, no key,
 * jobs from the last 7 days, newest first.
 *
 * <p>Jobicy's usage terms (github.com/Jobicy/remote-jobs-api): keep Jobicy as the source and the canonical
 * Jobicy job URL, send applicants to that URL, and start a new polling pass at most once an hour. So the
 * apply URL is the Jobicy page, the description ends with a "Source: Jobicy" line, and the seeded source
 * runs hourly. One request is made for each {@code geos} × {@code industries} pair (at most
 * {@value #MAX_REQUESTS}); a job listed under two pairs is kept once.
 *
 * <p>Config: {@code geos} (Jobicy geo slugs, default {@code anywhere}), {@code industries} (default
 * {@code engineering}), {@code count} per request (default {@value #DEFAULT_COUNT}), and the optional
 * {@code keywords} (title must name one) and {@code places} (the job's stated region must name one,
 * see {@link TextFilters#openTo}), because Jobicy's EMEA list also holds jobs open to one country only.
 */
public class JobicyConnector implements SourceConnector {

    public static final String TYPE = "jobicy";
    static final int DEFAULT_COUNT = 50;
    static final int MAX_REQUESTS = 6;
    private static final String BASE = "https://jobicy.com/api/jobs";

    private final JsonFetch json;
    private final String baseUrl;

    public JobicyConnector(JsonFetch json) {
        this(json, BASE);
    }

    JobicyConnector(JsonFetch json, String baseUrl) {
        this.json = json;
        this.baseUrl = baseUrl;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        List<String> geos = orDefault(source.config().strings("geos"), "anywhere");
        List<String> industries = orDefault(source.config().strings("industries"), "engineering");
        int count = Math.max(1, Math.min(200, source.config().integer("count", DEFAULT_COUNT)));
        List<String> keywords = TextFilters.normalised(source.config().strings("keywords"));
        List<String> places = TextFilters.normalised(source.config().strings("places"));

        Map<String, RawPosting> postings = new LinkedHashMap<>();
        int requests = 0;
        for (String geo : geos) {
            for (String industry : industries) {
                if (requests++ >= MAX_REQUESTS) {
                    return List.copyOf(postings.values());
                }
                JsonNode root = json.get(TYPE, url(baseUrl, count, geo, industry), source.rateLimitPerMinute());
                for (JsonNode job : root.path("jobs")) {
                    if (!TextFilters.anyKeyword(JsonText.text(job, "jobTitle"), keywords)
                            || !TextFilters.openTo(JsonText.text(job, "jobGeo"), places)) {
                        continue;
                    }
                    RawPosting posting = map(job);
                    if (posting != null) {
                        postings.putIfAbsent(posting.externalId(), posting);
                    }
                }
            }
        }
        return List.copyOf(postings.values());
    }

    static URI url(String baseUrl, int count, String geo, String industry) {
        return URI.create(baseUrl + "?count=" + count
                + "&geo=" + GreenhouseConnector.encode(geo)
                + "&industry=" + GreenhouseConnector.encode(industry));
    }

    private static List<String> orDefault(List<String> values, String fallback) {
        return values.isEmpty() ? List.of(fallback) : values;
    }

    private static RawPosting map(JsonNode job) {
        String id = JsonText.text(job, "id");
        String title = JsonText.text(job, "jobTitle");
        String url = JsonText.text(job, "url");
        if (id == null || title == null || url == null) {
            return null;
        }
        List<String> types = new ArrayList<>();
        job.path("jobType").forEach(type -> types.add(type.asString()));
        String level = JsonText.text(job, "jobLevel");
        String description = HtmlText.plain(JsonText.text(job, "jobDescription"));
        String text = HtmlText.join("\n",
                level == null || "Any".equalsIgnoreCase(level) ? null : "Level: " + level,
                salary(job),
                description,
                "Source: Jobicy, " + url);
        return new RawPosting(
                TYPE,
                id,
                JsonText.text(job, "companyName"),
                HtmlText.unescape(title),
                // Where the candidate must be, for example "Anywhere" or "Poland, UK".
                JsonText.text(job, "jobGeo"),
                RemotePolicy.REMOTE,
                text,
                // Applying happens on Jobicy's page (their attribution rule).
                ApplyChannel.WEB,
                url,
                null,
                HtmlText.instant(JsonText.text(job, "pubDate")),
                types.isEmpty() ? null : String.join(", ", types));
    }

    /** "Salary: 272000-408000 PLN yearly" when the job publishes pay, so the facets can read it. */
    static String salary(JsonNode job) {
        long min = job.path("salaryMin").asLong(0);
        long max = job.path("salaryMax").asLong(0);
        String currency = JsonText.text(job, "salaryCurrency");
        if ((min <= 0 && max <= 0) || currency == null) {
            return null;
        }
        String range = min > 0 && max > 0 ? min + "-" + max : String.valueOf(Math.max(min, max));
        String period = JsonText.text(job, "salaryPeriod");
        return "Salary: " + range + " " + currency + (period == null ? "" : " " + period);
    }
}
