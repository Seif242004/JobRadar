package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import com.jobradar.ingestion.infra.http.RobotsCache;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import tools.jackson.databind.JsonNode;

/**
 * Career sites on Oracle Recruiting (Oracle itself, Honeywell, Emerson, Nokia, Dell, Expleo): the search and the
 * job details that the site's own page loads, without signing in, while {@code robots.txt} allows the address.
 *
 * <p>Config: {@code host}, {@code site} (the site's number, as in its own addresses), {@code companyName},
 * {@code search} (default {@code Egypt}), {@code country} (default {@code EG}), {@code keywords} and
 * {@code skipWords} for the titles, and {@code maxJobsPerRun}. One request for the list and one for each job
 * kept.
 */
public class OracleRecruitingConnector implements SourceConnector {

    public static final String TYPE = "oracle";
    private static final int DEFAULT_MAX_JOBS = 20;
    private static final int LIST_LIMIT = 100;

    private final JsonFetch json;
    private final RobotsCache robots;

    public OracleRecruitingConnector(JsonFetch json, RobotsCache robots) {
        this.json = json;
        this.robots = robots;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        SourceConfig config = source.config();
        String host = config.require("host");
        String site = config.require("site");
        String country = config.string("country", "EG");
        List<String> keywords = TextFilters.normalised(config.strings("keywords"));
        List<String> skipWords = TextFilters.normalised(config.strings("skipWords"));
        int max = config.integer("maxJobsPerRun", DEFAULT_MAX_JOBS);

        URI search = api(host, "recruitingCEJobRequisitions", "&expand=requisitionList&finder=findReqs;siteNumber="
                + GreenhouseConnector.encode(site) + ",keyword=" + GreenhouseConnector.encode(config.string("search", "Egypt"))
                + ",limit=" + LIST_LIMIT + ",sortBy=POSTING_DATES_DESC");
        if (!robots.allows(search)) {
            throw new SourceFetchException(host + "'s robots.txt does not allow " + search.getPath());
        }
        List<RawPosting> postings = new ArrayList<>();
        JsonNode list = json.get(TYPE, search, source.rateLimitPerMinute()).path("items").path(0).path("requisitionList");
        for (JsonNode job : list) {
            String id = JsonText.text(job, "Id");
            String title = JsonText.text(job, "Title");
            if (postings.size() >= max) {
                break;
            }
            // The search also finds jobs elsewhere that only mention the word.
            if (id == null || title == null || !country.equalsIgnoreCase(JsonText.text(job, "PrimaryLocationCountry"))
                    || !TextFilters.anyKeyword(title, keywords) || TextFilters.hasWord(title, skipWords)) {
                continue;
            }
            JsonNode details;
            try {
                details = json.get(TYPE, api(host, "recruitingCEJobRequisitionDetails", "&expand=all&finder=ById;Id=%22"
                                + GreenhouseConnector.encode(id) + "%22,siteNumber=" + GreenhouseConnector.encode(site)),
                        source.rateLimitPerMinute()).path("items").path(0);
            } catch (SourceRateLimitedException e) {
                if (postings.isEmpty()) {
                    throw e;
                }
                break;
            } catch (SourceFetchException e) {
                continue; // one job taken down between the two requests does not fail the run
            }
            postings.add(new RawPosting(
                    TYPE,
                    site.toLowerCase(Locale.ROOT) + "@" + host + ":" + id,
                    config.string("companyName"),
                    HtmlText.unescape(title),
                    JsonText.text(job, "PrimaryLocation"),
                    remote(JsonText.text(job, "WorkplaceTypeCode")),
                    HtmlText.join("\n\n", plain(details, "ExternalDescriptionStr"),
                            plain(details, "ExternalResponsibilitiesStr"), plain(details, "ExternalQualificationsStr")),
                    ApplyChannel.WEB,
                    "https://" + host + "/hcmUI/CandidateExperience/en/sites/" + GreenhouseConnector.encode(site) + "/job/"
                            + GreenhouseConnector.encode(id),
                    HtmlText.instant(JsonText.text(details, "ExternalPostedEndDate")),
                    HtmlText.instant(JsonText.text(details, "ExternalPostedStartDate")),
                    JsonText.text(details, "JobSchedule")));
        }
        return postings;
    }

    private static URI api(String host, String resource, String query) {
        return URI.create("https://" + host + "/hcmRestApi/resources/latest/" + resource + "?onlyData=true" + query);
    }

    private static String plain(JsonNode details, String field) {
        String html = JsonText.text(details, field);
        return html == null ? null : HtmlText.plain(html);
    }

    private static RemotePolicy remote(String code) {
        return switch (code == null ? "" : code) {
            case "ORA_REMOTE" -> RemotePolicy.REMOTE;
            case "ORA_HYBRID" -> RemotePolicy.HYBRID;
            case "ORA_ON_SITE" -> RemotePolicy.ONSITE;
            default -> null;
        };
    }
}
