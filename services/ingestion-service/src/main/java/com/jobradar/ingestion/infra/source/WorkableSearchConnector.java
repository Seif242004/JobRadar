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
import tools.jackson.databind.JsonNode;

/**
 * Workable's public cross-employer job search, filtered by location (config {@code locations},
 * default Egypt). {@code GET https://jobs.workable.com/api/v1/jobs?location=Egypt}
 *
 * <p>One request per location and run, first page only (the newest postings). A search shows a
 * window, not a complete list, so postings are never closed for missing from it.
 */
public class WorkableSearchConnector implements SourceConnector {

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
        List<String> locations = source.config().strings("locations");
        List<RawPosting> postings = new ArrayList<>();
        for (String location : locations.isEmpty() ? List.of("Egypt") : locations) {
            URI uri = URI.create(SEARCH_URL + URLEncoder.encode(location, StandardCharsets.UTF_8));
            for (JsonNode job : json.get(TYPE, uri, source.rateLimitPerMinute()).path("jobs")) {
                RawPosting posting = map(job);
                if (posting != null) {
                    postings.add(posting);
                }
            }
        }
        return postings;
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
