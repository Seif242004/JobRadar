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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Arbeitnow's public job board API: jobs in Germany and Europe, many of them working-student
 * ({@code Werkstudent}) and internship roles, plus remote ones.
 * {@code GET https://www.arbeitnow.com/api/job-board-api?page=N}, no key, newest first, up to 300 jobs a page.
 *
 * <p>Most of the board is not software work, so a job is kept only when its title or tags contain
 * one of the config {@code keywords} (see {@link #matches}; an empty list keeps everything). Config {@code pages} caps the
 * requests per run (default 1). The apply URL is Arbeitnow's own job page, unchanged, and the
 * description ends with a "Source: Arbeitnow" line.
 */
public class ArbeitnowConnector implements SourceConnector {

    public static final String TYPE = "arbeitnow";
    static final int DEFAULT_PAGES = 1;
    static final int MAX_PAGES = 5;
    private static final String BASE = "https://www.arbeitnow.com/api/job-board-api";

    private final JsonFetch json;
    private final String baseUrl;

    public ArbeitnowConnector(JsonFetch json) {
        this(json, BASE);
    }

    ArbeitnowConnector(JsonFetch json, String baseUrl) {
        this.json = json;
        this.baseUrl = baseUrl;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        int pages = Math.max(1, Math.min(MAX_PAGES, source.config().integer("pages", DEFAULT_PAGES)));
        List<String> keywords = source.config().strings("keywords").stream()
                .map(k -> k.strip().toLowerCase(Locale.ROOT))
                .filter(k -> !k.isEmpty())
                .toList();
        List<RawPosting> postings = new ArrayList<>();
        for (int page = 1; page <= pages; page++) {
            JsonNode root = json.get(TYPE, pageUrl(baseUrl, page), source.rateLimitPerMinute());
            for (JsonNode job : root.path("data")) {
                if (!matches(job, keywords)) {
                    continue;
                }
                RawPosting posting = map(job);
                if (posting != null) {
                    postings.add(posting);
                }
            }
            // The last page has no "next" link.
            if (!root.path("links").path("next").isString()) {
                break;
            }
        }
        return postings;
    }

    static URI pageUrl(String baseUrl, int page) {
        return URI.create(baseUrl + "?page=" + page);
    }

    /**
     * True when a word of the title or tags starts with a keyword (so {@code software} finds the German
     * compound {@code Softwareentwicklung}), or when there are no keywords. Keywords of three letters or
     * fewer ({@code ai}, {@code it}) must be whole words, or they would match half the board.
     */
    static boolean matches(JsonNode job, List<String> keywords) {
        if (keywords.isEmpty()) {
            return true;
        }
        StringBuilder text = new StringBuilder(String.valueOf(JsonText.text(job, "title")));
        job.path("tags").forEach(tag -> text.append(' ').append(tag.asString()));
        String lower = text.toString().toLowerCase(Locale.ROOT);
        return keywords.stream().anyMatch(k -> keywordPattern(k).matcher(lower).find());
    }

    private static Pattern keywordPattern(String keyword) {
        String tail = keyword.length() <= 3 ? "\\b" : "";
        return Pattern.compile("\\b" + Pattern.quote(keyword) + tail, Pattern.UNICODE_CHARACTER_CLASS);
    }

    private static RawPosting map(JsonNode job) {
        String slug = JsonText.text(job, "slug");
        String title = JsonText.text(job, "title");
        String url = JsonText.text(job, "url");
        if (slug == null || title == null || url == null) {
            return null;
        }
        List<String> types = new ArrayList<>();
        job.path("job_types").forEach(type -> types.add(type.asString()));
        String description = HtmlText.plain(JsonText.text(job, "description"));
        String text = (types.isEmpty() ? "" : "Employment type: " + String.join(", ", types) + "\n")
                + (description == null ? "" : description + "\n")
                + "Source: Arbeitnow, " + url;
        long created = job.path("created_at").asLong(0);
        return new RawPosting(
                TYPE,
                slug,
                JsonText.text(job, "company_name"),
                title,
                JsonText.text(job, "location"),
                job.path("remote").asBoolean(false) ? RemotePolicy.REMOTE : RemotePolicy.UNKNOWN,
                text,
                ApplyChannel.WEB,
                url,
                null,
                created > 0 ? Instant.ofEpochSecond(created) : null,
                jobTypeHint(types));
    }

    /** Arbeitnow's German labels in the words the normalizer reads. */
    static String jobTypeHint(List<String> types) {
        String all = String.join(" ", types).toLowerCase(Locale.ROOT);
        if (all.contains("praktik") || all.contains("intern")) {
            return "Internship";
        }
        if (all.contains("werkstudent") || all.contains("student") || all.contains("teilzeit")
                || all.contains("parttime") || all.contains("part time") || all.contains("part-time")) {
            return "Part-time";
        }
        if (all.contains("vollzeit") || all.contains("fulltime") || all.contains("full time")
                || all.contains("full-time")) {
            return "Full-time";
        }
        return types.isEmpty() ? null : String.join(", ", types);
    }
}
