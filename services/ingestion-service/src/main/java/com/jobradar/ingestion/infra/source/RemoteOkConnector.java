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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Remote OK's public JSON feed: {@code GET https://remoteok.com/api}, no key, the newest remote jobs in one
 * array whose first entry is the legal notice.
 *
 * <p>Remote OK's API terms, stated in that first entry: link back to the job's Remote OK URL (a followed
 * link) and name Remote OK as the source, and don't use its logo. So the apply URL is the Remote OK page,
 * the description ends with a "Source: Remote OK" line, and no logo is stored. The feed changes slowly, so
 * the seeded source reads it every 6 hours.
 *
 * <p>Config: optional {@code keywords} (the position or a tag must name one) and {@code places} (the stated
 * location must name one; a blank location counts as open to all), because most of the feed is limited to
 * the US or UK. Two clean-ups: descriptions that arrive as UTF-8 read as Latin-1 ("donât") are repaired,
 * and the per-reader "please mention the word …" line is dropped, since its tag identifies the server that
 * read the feed, not the user.
 */
public class RemoteOkConnector implements SourceConnector {

    public static final String TYPE = "remoteok";
    private static final URI FEED = URI.create("https://remoteok.com/api");
    private static final Pattern MENTION_TAIL =
            Pattern.compile("(?is)(<br\\s*/?>\\s*)*Please mention the word\\b.*$");

    private final JsonFetch json;
    private final URI feed;

    public RemoteOkConnector(JsonFetch json) {
        this(json, FEED);
    }

    RemoteOkConnector(JsonFetch json, URI feed) {
        this.json = json;
        this.feed = feed;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        List<String> keywords = TextFilters.normalised(source.config().strings("keywords"));
        List<String> places = TextFilters.normalised(source.config().strings("places"));
        List<RawPosting> postings = new ArrayList<>();
        for (JsonNode job : json.get(TYPE, feed, source.rateLimitPerMinute())) {
            StringBuilder words = new StringBuilder(String.valueOf(JsonText.text(job, "position")));
            job.path("tags").forEach(tag -> words.append(' ').append(tag.asString()));
            if (!TextFilters.anyKeyword(words.toString(), keywords)
                    || !TextFilters.openTo(JsonText.text(job, "location"), places)) {
                continue;
            }
            RawPosting posting = map(job);
            if (posting != null) {
                postings.add(posting);
            }
        }
        return postings;
    }

    private static RawPosting map(JsonNode job) {
        // The legal notice has no id or position and drops out here.
        String id = JsonText.text(job, "id");
        String title = JsonText.text(job, "position");
        String url = JsonText.text(job, "url");
        if (id == null || title == null || url == null) {
            return null;
        }
        String html = JsonText.text(job, "description");
        String description = html == null ? null
                : HtmlText.plain(MENTION_TAIL.matcher(repairMojibake(html)).replaceFirst(""));
        String text = HtmlText.join("\n", salary(job), description, "Source: Remote OK, " + url);
        long epoch = job.path("epoch").asLong(0);
        Instant posted = epoch > 0 ? Instant.ofEpochSecond(epoch) : HtmlText.instant(JsonText.text(job, "date"));
        return new RawPosting(
                TYPE,
                id,
                repairMojibake(JsonText.text(job, "company")),
                HtmlText.unescape(repairMojibake(title)),
                JsonText.text(job, "location"),
                RemotePolicy.REMOTE,
                text,
                // Applying starts on Remote OK's page (their link-back rule).
                ApplyChannel.WEB,
                url,
                null,
                posted,
                null);
    }

    /** "Salary: 60000-90000 USD yearly" when the job publishes pay (Remote OK gives yearly USD). */
    static String salary(JsonNode job) {
        long min = job.path("salary_min").asLong(0);
        long max = job.path("salary_max").asLong(0);
        if (min <= 0 && max <= 0) {
            return null;
        }
        String range = min > 0 && max > 0 ? min + "-" + max : String.valueOf(Math.max(min, max));
        return "Salary: " + range + " USD yearly";
    }

    /**
     * Undoes UTF-8 text that was decoded as Latin-1 on the way into the feed ({@code â\u0080\u0099} back to
     * {@code ’}). Only when every character fits in one byte and the bytes are valid UTF-8, so correct text
     * and text with real non-Latin characters pass through unchanged.
     */
    static String repairMojibake(String text) {
        if (text == null || (text.indexOf('\u00e2') < 0 && text.indexOf('\u00c3') < 0 && text.indexOf('\u00c2') < 0)) {
            return text;
        }
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0xFF) {
                return text;
            }
        }
        byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
        var decoder = StandardCharsets.UTF_8.newDecoder();
        try {
            return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return text;
        }
    }
}
