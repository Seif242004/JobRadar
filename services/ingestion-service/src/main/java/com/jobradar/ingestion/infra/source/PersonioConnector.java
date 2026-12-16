package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.JsonFetch;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

/**
 * Personio's public XML job feed: no authentication, the whole board in one document.
 * {@code GET https://{company}.jobs.personio.de/xml}.
 */
public class PersonioConnector extends BoardConnector {

    public static final String TYPE = "personio";

    private final JsonFetch http;

    public PersonioConnector(JsonFetch http) {
        this.http = http;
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
        String host = Subdomains.require(token) + ".jobs.personio.de";
        Document xml = Jsoup.parse(http.text(TYPE, URI.create("https://" + host + "/xml"), perMinute), "", Parser.xmlParser());
        List<RawPosting> postings = new ArrayList<>();
        for (Element position : xml.select("position")) {
            String id = child(position, "id");
            String title = child(position, "name");
            if (id == null || title == null) {
                continue;
            }
            StringBuilder description = new StringBuilder();
            for (Element part : position.select("jobDescriptions jobDescription")) {
                String heading = child(part, "name");
                String value = child(part, "value");
                if (value != null) {
                    if (heading != null) {
                        description.append("<h3>").append(heading).append("</h3>");
                    }
                    description.append(value).append('\n');
                }
            }
            String subcompany = child(position, "subcompany");
            postings.add(new RawPosting(
                    TYPE,
                    id,
                    companyName != null ? companyName : subcompany != null ? subcompany : token,
                    title,
                    child(position, "office"),
                    null,
                    description.isEmpty() ? null : HtmlText.plain(description.toString()),
                    ApplyChannel.ATS,
                    "https://" + host + "/job/" + id,
                    null,
                    HtmlText.instant(child(position, "createdAt")),
                    HtmlText.join(", ", child(position, "schedule"), child(position, "employmentType"))));
        }
        return postings;
    }

    @Override
    String externalId(String token, String jobId) {
        return jobId;
    }

    private static String child(Element parent, String tag) {
        for (Element element : parent.children()) {
            if (element.tagName().equals(tag)) {
                return HtmlText.blankToNull(element.text());
            }
        }
        return null;
    }
}
