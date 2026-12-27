package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * Himalayas' official jobs API, filtered to roles open to one country (config {@code country},
 * default Egypt; worldwide roles included).
 * {@code GET https://himalayas.app/jobs/api/search?country=Egypt&page=N}. Every endpoint works without a
 * key; callers without one share a public allowance, so a free key ({@code HIMALAYAS_API_KEY}, sent as a
 * bearer token) only makes a refusal less likely.
 *
 * <p>Config: {@code country}, {@code pages}, and optionally {@code seniority} (for example
 * {@code Entry-level}), {@code employmentType} ({@code Intern}), {@code queries}, {@code sort}
 * ({@code recent}), {@code keywords} and {@code skipWords}. Each query is a search of its own with
 * {@code pages} pages. The feed covers every profession, so a title must name a keyword and no skipped word.
 *
 * <p>Its terms: jobs may be shown in your own app, never forwarded to other job boards or
 * aggregators; show a visible source link; use the application link unchanged. So the apply URL is
 * the unchanged {@code applicationLink} and the description ends with a "Source: Himalayas" line.
 * The limit is 60 requests a minute and 10,000 a day; a run makes at most {@code pages} requests for each query.
 */
public class HimalayasConnector implements SourceConnector {

    public static final String TYPE = "himalayas";
    static final int DEFAULT_PAGES = 3;
    private static final int PAGE_SIZE = 20;
    private static final String BASE = "https://himalayas.app/jobs/api/search?country=";

    private final JsonFetch json;
    private final String apiKey;

    public HimalayasConnector(JsonFetch json, String apiKey) {
        this.json = json;
        this.apiKey = apiKey == null ? "" : apiKey.strip();
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        List<RawPosting> postings = new ArrayList<>();
        int pages = source.config().integer("pages", DEFAULT_PAGES);
        List<String> keywords = TextFilters.normalised(source.config().strings("keywords"));
        Map<String, String> headers = apiKey.isEmpty() ? Map.of() : Map.of("Authorization", "Bearer " + apiKey);
        List<String> skipWords = TextFilters.normalised(source.config().strings("skipWords"));
        List<String> queries = source.config().strings("queries");
        Set<String> seen = new HashSet<>();
        for (String query : queries.isEmpty() ? List.of("") : queries) {
            for (int page = 1; page <= pages; page++) {
                JsonNode jobs = json.get(TYPE, pageUrl(source.config(), query, page), headers, source.rateLimitPerMinute())
                        .path("jobs");
                for (JsonNode job : jobs) {
                    RawPosting posting = map(job);
                    if (posting != null && TextFilters.anyKeyword(posting.title(), keywords)
                            && !TextFilters.hasWord(posting.title(), skipWords) && seen.add(posting.externalId())) {
                        postings.add(posting);
                    }
                }
                if (jobs.size() < PAGE_SIZE) {
                    break;
                }
            }
        }
        return postings;
    }

    static URI pageUrl(SourceConfig config, String query, int page) {
        StringBuilder url = new StringBuilder(BASE).append(GreenhouseConnector.encode(config.string("country", "Egypt")));
        append(url, "q", query);
        append(url, "seniority", config.string("seniority", ""));
        append(url, "employment_type", config.string("employmentType", ""));
        append(url, "sort", config.string("sort", ""));
        return URI.create(url.append("&page=").append(page).toString());
    }

    private static void append(StringBuilder url, String parameter, String value) {
        if (!value.isBlank()) {
            url.append('&').append(parameter).append('=').append(GreenhouseConnector.encode(value.strip()));
        }
    }

    private static RawPosting map(JsonNode job) {
        String guid = JsonText.text(job, "guid");
        String title = JsonText.text(job, "title");
        if (guid == null || title == null) {
            return null;
        }
        List<String> places = new ArrayList<>();
        job.path("locationRestrictions").forEach(place -> places.add(place.asString()));
        String description = HtmlText.plain(JsonText.text(job, "description"));
        String employment = JsonText.text(job, "employmentType");
        String text = (employment == null ? "" : "Employment type: " + employment + "\n")
                + (description == null ? "" : description + "\n")
                + "Source: Himalayas, " + guid;
        long published = job.path("pubDate").asLong(0);
        long expiry = job.path("expiryDate").asLong(0);
        String link = JsonText.text(job, "applicationLink");
        return new RawPosting(
                TYPE,
                guid,
                JsonText.text(job, "companyName"),
                title,
                // An empty restriction list means open worldwide.
                places.isEmpty() ? "Worldwide" : String.join(", ", places),
                RemotePolicy.REMOTE,
                text,
                ApplyChannel.WEB,
                link != null ? link : guid,
                expiry > 0 ? Instant.ofEpochSecond(expiry) : null,
                published > 0 ? Instant.ofEpochSecond(published) : null,
                employment);
    }
}
