package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Lever Postings API: public, no authentication for published postings.
 * {@code GET https://api.lever.co/v0/postings/{token}?mode=json}. Board tokens are case-sensitive.
 */
public class LeverConnector extends BoardConnector {

    public static final String TYPE = "lever";
    private static final String BASE_URL = "https://api.lever.co/v0/postings/";

    private final JsonFetch json;

    public LeverConnector(JsonFetch json) {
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
        URI uri = URI.create(BASE_URL + GreenhouseConnector.encode(token) + "?mode=json");
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, uri, perMinute)) {
            map(job, companyName == null ? token : companyName).ifPresent(postings::add);
        }
        return postings;
    }

    @Override
    public Optional<RawPosting> fetchJob(AtsJobRef ref, int perMinute) {
        URI uri = URI.create(BASE_URL + GreenhouseConnector.encode(ref.boardToken()) + "/"
                + GreenhouseConnector.encode(ref.jobId()) + "?mode=json");
        return json.find(TYPE, uri, perMinute).flatMap(job -> map(job, ref.boardToken()));
    }

    @Override
    String externalId(String token, String jobId) {
        return jobId; // a UUID, unique across boards
    }

    private static Optional<RawPosting> map(JsonNode job, String companyName) {
        String id = JsonText.text(job, "id");
        String title = JsonText.text(job, "text");
        if (id == null || title == null) {
            return Optional.empty();
        }
        String applyUrl = JsonText.text(job, "applyUrl");
        JsonNode categories = job.path("categories");
        return Optional.of(new RawPosting(
                TYPE,
                id,
                companyName,
                title,
                JsonText.text(categories, "location"),
                remotePolicy(JsonText.text(job, "workplaceType")),
                description(job),
                ApplyChannel.ATS,
                applyUrl != null ? applyUrl : JsonText.text(job, "hostedUrl"),
                null,
                createdAt(job),
                JsonText.text(categories, "commitment")));
    }

    /** Lever values: remote, hybrid, onsite, unspecified. */
    static RemotePolicy remotePolicy(String workplaceType) {
        if (workplaceType == null) {
            return null;
        }
        return switch (workplaceType.toLowerCase(java.util.Locale.ROOT)) {
            case "remote" -> RemotePolicy.REMOTE;
            case "hybrid" -> RemotePolicy.HYBRID;
            case "onsite", "on-site", "on_site" -> RemotePolicy.ONSITE;
            default -> null;
        };
    }

    /** {@code createdAt} is epoch milliseconds. */
    private static Instant createdAt(JsonNode job) {
        JsonNode createdAt = job.path("createdAt");
        return createdAt.isNumber() ? Instant.ofEpochMilli(createdAt.asLong()) : null;
    }

    /** Intro, then each list (responsibilities, requirements) under its heading, then the closing text. */
    private static String description(JsonNode job) {
        StringBuilder lists = new StringBuilder();
        for (JsonNode list : job.path("lists")) {
            String section = HtmlText.join("\n", JsonText.text(list, "text"), HtmlText.plain(JsonText.text(list, "content")));
            if (section != null) {
                lists.append(lists.isEmpty() ? "" : "\n\n").append(section);
            }
        }
        return HtmlText.join("\n\n", JsonText.text(job, "descriptionPlain"), lists.toString(),
                JsonText.text(job, "additionalPlain"));
    }
}
