package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Recruitee careers site API: no authentication, the whole board in one answer.
 * {@code GET https://{company}.recruitee.com/api/offers/}.
 */
public class RecruiteeConnector extends BoardConnector {

    public static final String TYPE = "recruitee";

    private final JsonFetch json;

    public RecruiteeConnector(JsonFetch json) {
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
        URI uri = URI.create("https://" + Subdomains.require(token) + ".recruitee.com/api/offers/");
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode offer : json.get(TYPE, uri, perMinute).path("offers")) {
            String id = JsonText.text(offer, "id");
            String title = JsonText.text(offer, "title");
            String status = JsonText.text(offer, "status");
            if (id == null || title == null || (status != null && !status.equals("published"))) {
                continue;
            }
            String description = HtmlText.join("\n", JsonText.text(offer, "description"), JsonText.text(offer, "requirements"));
            String apply = JsonText.text(offer, "careers_apply_url");
            String name = companyName != null ? companyName : JsonText.text(offer, "company_name");
            postings.add(new RawPosting(
                    TYPE,
                    id,
                    name != null ? name : token,
                    title,
                    firstNonNull(JsonText.text(offer, "location"),
                            HtmlText.join(", ", JsonText.text(offer, "city"), JsonText.text(offer, "country"))),
                    remotePolicy(offer),
                    description == null ? null : HtmlText.plain(description),
                    ApplyChannel.ATS,
                    apply != null ? apply : JsonText.text(offer, "careers_url"),
                    null,
                    publishedAt(JsonText.text(offer, "published_at")),
                    JsonText.text(offer, "employment_type_code")));
        }
        return postings;
    }

    @Override
    String externalId(String token, String jobId) {
        return jobId;
    }

    private static RemotePolicy remotePolicy(JsonNode offer) {
        if (offer.path("remote").asBoolean(false)) {
            return RemotePolicy.REMOTE;
        }
        if (offer.path("hybrid").asBoolean(false)) {
            return RemotePolicy.HYBRID;
        }
        if (offer.path("on_site").asBoolean(false)) {
            return RemotePolicy.ONSITE;
        }
        return null;
    }

    /** Recruitee writes {@code 2026-11-02 09:15:00 UTC}. */
    static Instant publishedAt(String value) {
        if (value == null) {
            return null;
        }
        String iso = value.strip().replace(" UTC", "Z").replaceFirst(" ", "T");
        return HtmlText.instant(iso);
    }

    private static String firstNonNull(String first, String second) {
        return first != null ? first : second;
    }
}
