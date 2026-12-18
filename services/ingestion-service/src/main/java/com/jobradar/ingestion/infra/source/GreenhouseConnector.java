package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Greenhouse Job Board API: public, no authentication for reading jobs.
 * {@code GET https://boards-api.greenhouse.io/v1/boards/{token}/jobs?content=true}
 *
 * <p>Boards hosted on Greenhouse's EU instance (job-boards.eu.greenhouse.io, used by many German
 * employers) answer only on the EU API, so such a source sets {@code region: eu}.
 */
public class GreenhouseConnector extends BoardConnector {

    public static final String TYPE = "greenhouse";
    static final String US_API = "https://boards-api.greenhouse.io/v1/boards/";
    static final String EU_API = "https://boards-api.eu.greenhouse.io/v1/boards/";
    private final String baseUrl;
    private final String euBaseUrl;
    private final JsonFetch json;

    public GreenhouseConnector(JsonFetch json) {
        this(json, US_API, EU_API);
    }

    /** @param baseUrl overridable so the integration test can point at a local stub board */
    public GreenhouseConnector(JsonFetch json, String baseUrl) {
        this(json, baseUrl, baseUrl);
    }

    GreenhouseConnector(JsonFetch json, String baseUrl, String euBaseUrl) {
        this.json = json;
        this.baseUrl = baseUrl;
        this.euBaseUrl = euBaseUrl;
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
        return fetchBoard(token, companyName, perMinute, baseUrl);
    }

    @Override
    List<RawPosting> fetchBoard(String token, String companyName, int perMinute, SourceConfig config) {
        boolean eu = "eu".equalsIgnoreCase(config.string("region", "us"));
        return fetchBoard(token, companyName, perMinute, eu ? euBaseUrl : baseUrl);
    }

    private List<RawPosting> fetchBoard(String token, String companyName, int perMinute, String base) {
        URI uri = URI.create(base + encode(token) + "/jobs?content=true");
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, uri, perMinute).path("jobs")) {
            map(job, token, companyName).ifPresent(postings::add);
        }
        return postings;
    }

    @Override
    public Optional<RawPosting> fetchJob(AtsJobRef ref, int perMinute) {
        URI uri = URI.create(baseUrl + encode(ref.boardToken()) + "/jobs/" + encode(ref.jobId()));
        return json.find(TYPE, uri, perMinute).flatMap(job -> map(job, ref.boardToken(), null));
    }

    @Override
    String externalId(String token, String jobId) {
        // Job IDs are unique per Greenhouse instance, not globally: prefix the board.
        return token + ":" + jobId;
    }

    private Optional<RawPosting> map(JsonNode job, String token, String companyName) {
        String id = JsonText.text(job, "id");
        String title = JsonText.text(job, "title");
        if (id == null || title == null) {
            return Optional.empty();
        }
        String location = JsonText.text(job.path("location"), "name");
        String company = companyName != null ? companyName
                : Optional.ofNullable(JsonText.text(job, "company_name")).orElse(token);
        return Optional.of(new RawPosting(
                TYPE,
                externalId(token, id),
                company,
                title,
                location,
                remotePolicy(location),
                // "content" is HTML with its markup entity-escaped once more.
                HtmlText.plain(HtmlText.unescape(JsonText.text(job, "content"))),
                ApplyChannel.ATS,
                JsonText.text(job, "absolute_url"),
                HtmlText.instant(JsonText.text(job, "application_deadline")),
                HtmlText.instant(JsonText.text(job, "first_published")),
                null));
    }

    /** Greenhouse has no workplace field; only an explicit "Remote" in the location is trusted. */
    private static RemotePolicy remotePolicy(String location) {
        return location != null && location.toLowerCase(Locale.ROOT).contains("remote") ? RemotePolicy.REMOTE : null;
    }

    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
