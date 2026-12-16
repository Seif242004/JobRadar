package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Breezy HR's public board feed: no authentication, the whole board as a JSON array.
 * {@code GET https://{company}.breezy.hr/json}. The feed has no description; the matcher scores
 * these on title, location and company until the posting is opened.
 */
public class BreezyConnector extends BoardConnector {

    public static final String TYPE = "breezy";

    private final JsonFetch json;

    public BreezyConnector(JsonFetch json) {
        this.json = json;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String atsType() {
        return TYPE;
    }

    @Override
    List<RawPosting> fetchBoard(String token, String companyName, int perMinute) {
        URI uri = URI.create("https://" + Subdomains.require(token) + ".breezy.hr/json");
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, uri, perMinute)) {
            String id = JsonText.text(job, "id");
            String title = JsonText.text(job, "name");
            if (id == null || title == null) {
                continue;
            }
            JsonNode location = job.path("location");
            String name = companyName != null ? companyName : JsonText.text(job.path("company"), "name");
            postings.add(new RawPosting(
                    TYPE,
                    id,
                    name != null ? name : token,
                    title,
                    firstNonNull(JsonText.text(location, "name"),
                            HtmlText.join(", ", JsonText.text(location, "city"), JsonText.text(location.path("country"), "name"))),
                    location.path("is_remote").asBoolean(false) ? RemotePolicy.REMOTE : null,
                    null,
                    ApplyChannel.ATS,
                    JsonText.text(job, "url"),
                    null,
                    HtmlText.instant(JsonText.text(job, "published_date")),
                    JsonText.text(job.path("type"), "name")));
        }
        return postings;
    }

    @Override
    String externalId(String token, String jobId) {
        return jobId;
    }

    private static String firstNonNull(String first, String second) {
        return first != null ? first : second;
    }
}
