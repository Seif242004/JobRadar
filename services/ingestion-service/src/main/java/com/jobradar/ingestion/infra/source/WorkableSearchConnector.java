package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * Workable's public cross-employer job search, filtered by location (config {@code locations},
 * default Egypt). {@code GET https://jobs.workable.com/api/v1/jobs?location=Egypt&query=intern}
 *
 * <p>The search orders by its own relevance, not by date, and a location alone returns every profession: of
 * the first 40 jobs in Egypt, 5 were software roles. So {@code queries} asks for the roles wanted, reading
 * {@code pages} pages of each (default 1), and {@code keywords} keeps the titles that name one. A search
 * shows a window, not a complete list, so postings are never closed for missing from it.
 *
 * <p>Workable refuses an address after eight or so requests. A run that already has postings by then keeps
 * them and ends; one refused at its first request reports the refusal, and the source is paused.
 */
public class WorkableSearchConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(WorkableSearchConnector.class);

    public static final String TYPE = "workable";
    private static final String SEARCH_URL = "https://jobs.workable.com/api/v1/jobs?location=";

    private final JsonFetch json;

    public WorkableSearchConnector(JsonFetch json) {
        this.json = json;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        List<String> locations = orDefault(source.config().strings("locations"), "Egypt");
        List<String> queries = orDefault(source.config().strings("queries"), "");
        List<String> keywords = TextFilters.normalised(source.config().strings("keywords"));
        int pages = Math.max(1, source.config().integer("pages", 1));

        Map<String, RawPosting> postings = new LinkedHashMap<>();
        try {
            read(source, locations, queries, pages, keywords, postings);
        } catch (SourceRateLimitedException e) {
            if (postings.isEmpty()) {
                throw e;
            }
            log.info("{}: refused after {} postings; keeping them", source.key(), postings.size());
        }
        return List.copyOf(postings.values());
    }

    private void read(SourceDefinition source, List<String> locations, List<String> queries, int pages,
            List<String> keywords, Map<String, RawPosting> postings) {
        for (String location : locations) {
            for (String query : queries) {
                String next = null;
                for (int page = 0; page < pages; page++) {
                    JsonNode answer = json.get(TYPE, url(location, query, next), source.rateLimitPerMinute());
                    for (JsonNode job : answer.path("jobs")) {
                        RawPosting posting = map(job);
                        if (posting != null && TextFilters.anyKeyword(posting.title(), keywords)) {
                            postings.putIfAbsent(posting.externalId(), posting);
                        }
                    }
                    next = JsonText.text(answer, "nextPageToken");
                    if (next == null) {
                        break;
                    }
                }
            }
        }
    }

    static URI url(String location, String query, String pageToken) {
        return URI.create(SEARCH_URL + encode(location)
                + (query.isBlank() ? "" : "&query=" + encode(query))
                + (pageToken == null ? "" : "&pageToken=" + encode(pageToken)));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static List<String> orDefault(List<String> values, String fallback) {
        return values.isEmpty() ? List.of(fallback) : values;
    }

    private static RawPosting map(JsonNode job) {
        String id = JsonText.text(job, "id");
        String title = JsonText.text(job, "title");
        if (id == null || title == null || !"published".equals(JsonText.text(job, "state"))) {
            return null;
        }
        JsonNode location = job.path("location");
        return new RawPosting(
                TYPE,
                id,
                JsonText.text(job.path("company"), "title"),
                title,
                // "Cairo, Egypt": the form the other sources use, so content hashes line up.
                HtmlText.join(", ", JsonText.text(location, "city"), JsonText.text(location, "countryName")),
                remotePolicy(JsonText.text(job, "workplace")),
                HtmlText.join("\n\n",
                        HtmlText.plain(JsonText.text(job, "description")),
                        HtmlText.plain(JsonText.text(job, "requirementsSection")),
                        HtmlText.plain(JsonText.text(job, "benefitsSection"))),
                ApplyChannel.ATS,
                JsonText.text(job, "url"),
                null,
                HtmlText.instant(JsonText.text(job, "created")),
                JsonText.text(job, "employmentType"));
    }

    /** Workable values: remote, hybrid, on_site. */
    private static RemotePolicy remotePolicy(String workplace) {
        return LeverConnector.remotePolicy(workplace);
    }
}
