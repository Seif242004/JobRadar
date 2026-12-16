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
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Remotive's public remote-jobs API. {@code GET https://remotive.com/api/remote-jobs}
 *
 * <p>Remotive's terms, as stated in every response: at most 4 requests a day, link back to the
 * Remotive URL and name Remotive as the source, never republish to other job sites. So the seeded
 * source runs every 6 hours with {@code maxRunsPerDay: 4}, the apply URL is the Remotive page
 * itself and {@code posting.source} is {@code remotive}. Remotive delays jobs by 24 hours, so they
 * never count as hot.
 */
public class RemotiveConnector implements SourceConnector {

    public static final String TYPE = "remotive";
    private static final URI FEED = URI.create("https://remotive.com/api/remote-jobs");

    private final JsonFetch json;

    public RemotiveConnector(JsonFetch json) {
        this.json = json;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        String category = source.config().string("category");
        URI uri = category == null ? FEED : URI.create(FEED + "?category=" + GreenhouseConnector.encode(category));
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, uri, source.rateLimitPerMinute()).path("jobs")) {
            String id = JsonText.text(job, "id");
            String title = JsonText.text(job, "title");
            if (id == null || title == null) {
                continue;
            }
            postings.add(new RawPosting(
                    TYPE,
                    id,
                    JsonText.text(job, "company_name"),
                    title,
                    // Where the candidate must be, for example "Worldwide" or "USA".
                    JsonText.text(job, "candidate_required_location"),
                    RemotePolicy.REMOTE,
                    HtmlText.plain(JsonText.text(job, "description")),
                    // Applying happens on Remotive's own page (link-back rule).
                    ApplyChannel.WEB,
                    JsonText.text(job, "url"),
                    null,
                    // No offset in the feed; read as UTC.
                    HtmlText.instant(JsonText.text(job, "publication_date")),
                    JsonText.text(job, "job_type")));
        }
        return postings;
    }
}
