package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import tools.jackson.databind.JsonNode;

/**
 * SmartRecruiters public Posting API: no authentication.
 * {@code GET https://api.smartrecruiters.com/v1/companies/{company}/postings?limit=100&offset=N} lists the
 * board page by page; the list carries no description, so each posting's detail
 * ({@code .../postings/{id}}) is read for its job ad, up to {@link #MAX_DETAILS} per run.
 */
public class SmartRecruitersConnector extends BoardConnector {

    public static final String TYPE = "smartrecruiters";
    private static final String BASE_URL = "https://api.smartrecruiters.com/v1/companies/";
    private static final int PAGE_SIZE = 100;
    /** Pages read before a board is cut off; 1,000 postings is far beyond any MENA board. */
    private static final int MAX_PAGES = 10;
    /** Detail requests per run; postings past this keep a null description until a later run. */
    static final int MAX_DETAILS = 60;

    private final JsonFetch json;

    public SmartRecruitersConnector(JsonFetch json) {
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
        return fetchBoard(token, companyName, perMinute, SourceConfig.EMPTY);
    }

    /**
     * {@code country} (ISO code, e.g. {@code eg}) keeps a large employer's board to one country, so
     * its page and detail budget goes on jobs that can match instead of other continents. A title that names
     * none of the {@code keywords} is left out here, before its text costs a request.
     */
    @Override
    List<RawPosting> fetchBoard(String token, String companyName, int perMinute, SourceConfig config) {
        String company = GreenhouseConnector.encode(token);
        String country = config.string("country", "").trim().toLowerCase(Locale.ROOT);
        List<String> keywords = TextFilters.normalised(config.strings("keywords"));
        String filter = country.matches("[a-z]{2}") ? "&country=" + country : "";
        List<RawPosting> postings = new ArrayList<>();
        int details = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            URI uri = URI.create(BASE_URL + company + "/postings?limit=" + PAGE_SIZE + "&offset=" + page * PAGE_SIZE
                    + filter);
            JsonNode body = json.get(TYPE, uri, perMinute);
            JsonNode content = body.path("content");
            for (JsonNode job : content) {
                String id = JsonText.text(job, "id");
                String title = JsonText.text(job, "name");
                if (id == null || title == null || !TextFilters.anyKeyword(title, keywords)) {
                    continue;
                }
                String description = null;
                if (details < MAX_DETAILS) {
                    details++;
                    description = json.find(TYPE, URI.create(BASE_URL + company + "/postings/" + GreenhouseConnector.encode(id)),
                            perMinute).map(SmartRecruitersConnector::jobAd).orElse(null);
                }
                String name = companyName != null ? companyName : JsonText.text(job.path("company"), "name");
                postings.add(new RawPosting(
                        TYPE,
                        id,
                        name != null ? name : token,
                        title,
                        location(job.path("location")),
                        remotePolicy(job.path("location")),
                        description,
                        ApplyChannel.ATS,
                        "https://jobs.smartrecruiters.com/" + company + "/" + id,
                        null,
                        HtmlText.instant(JsonText.text(job, "releasedDate")),
                        JsonText.text(job.path("typeOfEmployment"), "label")));
            }
            int total = body.path("totalFound").asInt(0);
            if (content.size() < PAGE_SIZE || (page + 1) * PAGE_SIZE >= total) {
                break;
            }
        }
        return postings;
    }

    @Override
    String externalId(String token, String jobId) {
        return jobId;
    }

    /** The job ad's sections joined in reading order, as plain text. */
    static String jobAd(JsonNode detail) {
        JsonNode sections = detail.path("jobAd").path("sections");
        StringBuilder html = new StringBuilder();
        for (String section : List.of("companyDescription", "jobDescription", "qualifications", "additionalInformation")) {
            String text = JsonText.text(sections.path(section), "text");
            if (text != null) {
                html.append(text).append("\n");
            }
        }
        return html.isEmpty() ? null : HtmlText.plain(html.toString());
    }

    private static String location(JsonNode location) {
        String full = JsonText.text(location, "fullLocation");
        // "Cairo, , Egypt" when the region is empty.
        return full != null ? full.replaceAll("(\\s*,)+\\s*", ", ")
                : HtmlText.join(", ", JsonText.text(location, "city"), JsonText.text(location, "region"),
                        JsonText.text(location, "country"));
    }

    private static RemotePolicy remotePolicy(JsonNode location) {
        if (location.path("remote").asBoolean(false)) {
            return RemotePolicy.REMOTE;
        }
        if (location.path("hybrid").asBoolean(false)) {
            return RemotePolicy.HYBRID;
        }
        return null;
    }
}
