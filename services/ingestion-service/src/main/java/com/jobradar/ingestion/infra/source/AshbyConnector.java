package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Ashby public job board API: no authentication for listed postings.
 * {@code GET https://api.ashbyhq.com/posting-api/job-board/{token}}.
 */
public class AshbyConnector extends BoardConnector {

    public static final String TYPE = "ashby";
    private static final String BASE_URL = "https://api.ashbyhq.com/posting-api/job-board/";

    private final JsonFetch json;

    public AshbyConnector(JsonFetch json) {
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
        URI uri = URI.create(BASE_URL + GreenhouseConnector.encode(token));
        String company = companyName == null ? token : companyName;
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, uri, perMinute).path("jobs")) {
            String id = JsonText.text(job, "id");
            String title = JsonText.text(job, "title");
            if (id == null || title == null || !job.path("isListed").asBoolean(true)) {
                continue;
            }
            String applyUrl = JsonText.text(job, "applyUrl");
            postings.add(new RawPosting(
                    TYPE,
                    id,
                    company,
                    title,
                    JsonText.text(job, "location"),
                    LeverConnector.remotePolicy(JsonText.text(job, "workplaceType")),
                    JsonText.text(job, "descriptionPlain"),
                    ApplyChannel.ATS,
                    applyUrl != null ? applyUrl : JsonText.text(job, "jobUrl"),
                    null,
                    HtmlText.instant(JsonText.text(job, "publishedAt")),
                    JsonText.text(job, "employmentType")));
        }
        return postings;
    }

    @Override
    String externalId(String token, String jobId) {
        return jobId;
    }
}
