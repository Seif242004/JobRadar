package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceFetchException;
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
import tools.jackson.databind.JsonNode;

/**
 * Career sites on Symphony Talent's M-Cloud (DXC): the job search that the site's own page loads, without
 * signing in, while {@code robots.txt} allows the address. The list carries each job's full text, so one request
 * reads up to 100 jobs.
 *
 * <p>Config: {@code organization} (the employer's number, in its page's search settings), {@code companyName},
 * {@code country} (default {@code EG}), {@code keywords} and {@code skipWords} for the titles.
 */
public class MCloudConnector implements SourceConnector {

    public static final String TYPE = "mcloud";
    static final String API = "https://jobsapi-internal.m-cloud.io/api/job";
    private static final int PAGE = 100;

    private final JsonFetch json;
    private final RobotsCache robots;

    public MCloudConnector(JsonFetch json, RobotsCache robots) {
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
        String organization = config.require("organization");
        List<String> keywords = TextFilters.normalised(config.strings("keywords"));
        List<String> skipWords = TextFilters.normalised(config.strings("skipWords"));
        URI search = URI.create(API + "?Organization=" + GreenhouseConnector.encode(organization) + "&Limit=" + PAGE
                + "&offset=1&facet%5B%5D=primary_country%3A" + GreenhouseConnector.encode(config.string("country", "EG")));
        if (!robots.allows(search)) {
            throw new SourceFetchException(search.getHost() + "'s robots.txt does not allow " + search.getPath());
        }
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, search, source.rateLimitPerMinute()).path("queryResult")) {
            String id = JsonText.text(job, "clientid");
            String title = JsonText.text(job, "title");
            String page = JsonText.text(job, "url");
            if (id == null || title == null || page == null || !page.startsWith("https://")
                    || !TextFilters.anyKeyword(title, keywords) || TextFilters.hasWord(title, skipWords)) {
                continue;
            }
            String city = JsonText.text(job, "primary_city");
            String country = JsonText.text(job, "compliment");
            String text = JsonText.text(job, "description");
            postings.add(new RawPosting(TYPE, organization + ":" + id, config.string("companyName"), HtmlText.unescape(title),
                    city == null ? country : country == null ? city : city + ", " + country, null,
                    text == null ? null : HtmlText.plain(text), ApplyChannel.WEB, page,
                    HtmlText.instant(JsonText.text(job, "close_date")), HtmlText.instant(JsonText.text(job, "open_date")),
                    JsonText.text(job, "employment_type")));
        }
        return postings;
    }
}
