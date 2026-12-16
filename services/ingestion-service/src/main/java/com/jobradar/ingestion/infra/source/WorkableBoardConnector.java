package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.HtmlText;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.JsonText;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * Workable company widget: the public job list every Workable careers page loads.
 * {@code GET https://apply.workable.com/api/v1/widget/accounts/{token}?details=true}
 *
 * <p>Response shape: {@code {name, description, jobs: [{title, shortcode, shortlink, url,
 * department, city, state, country, telecommuting, published_on, description}]}}. A posting open
 * in several countries comes back once per location with the same {@code shortcode}; those
 * entries are folded into one posting.
 *
 * <p>Cloudflare fronts every Workable tenant on one host and answers HTTP 429 with a
 * {@code Retry-After} of hours when it limits an IP. That surfaces as a rate-limited run and the
 * source backs off; the limit is not worked around.
 */
public class WorkableBoardConnector extends BoardConnector {

    public static final String TYPE = "workable-board";
    private static final String BASE_URL = "https://apply.workable.com/api/v1/widget/accounts/";
    private static final String LOCATION_SEPARATOR = "; ";

    private final JsonFetch json;
    private final Clock clock;

    public WorkableBoardConnector(JsonFetch json, Clock clock) {
        this.json = json;
        this.clock = clock;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String atsType() {
        return "workable";
    }

    /** One accumulating posting while its fanned-out location entries are folded. */
    private static final class Folded {
        final JsonNode first;
        final Set<String> locations = new LinkedHashSet<>();
        boolean telecommuting;

        Folded(JsonNode first) {
            this.first = first;
        }
    }

    @Override
    List<RawPosting> fetchBoard(String token, String companyName, int perMinute) {
        URI uri = URI.create(BASE_URL + GreenhouseConnector.encode(token) + "?details=true");
        JsonNode board = json.get(TYPE, uri, perMinute);
        String company = companyName != null ? companyName
                : java.util.Optional.ofNullable(JsonText.text(board, "name")).orElse(token);

        Map<String, Folded> byShortcode = new LinkedHashMap<>();
        for (JsonNode job : board.path("jobs")) {
            String shortcode = JsonText.text(job, "shortcode");
            if (shortcode == null || JsonText.text(job, "title") == null) {
                continue;
            }
            Folded folded = byShortcode.computeIfAbsent(shortcode, key -> new Folded(job));
            String location = HtmlText.join(", ", JsonText.text(job, "city"), JsonText.text(job, "country"));
            if (location != null) {
                folded.locations.add(location);
            }
            folded.telecommuting |= job.path("telecommuting").asBoolean(false);
        }

        List<RawPosting> postings = new ArrayList<>();
        for (Map.Entry<String, Folded> entry : byShortcode.entrySet()) {
            Folded folded = entry.getValue();
            JsonNode job = folded.first;
            String url = JsonText.text(job, "shortlink");
            postings.add(new RawPosting(
                    TYPE,
                    externalId(token, entry.getKey()),
                    company,
                    JsonText.text(job, "title"),
                    folded.locations.isEmpty() ? null : String.join(LOCATION_SEPARATOR, folded.locations),
                    folded.telecommuting ? RemotePolicy.REMOTE : null,
                    HtmlText.plain(JsonText.text(job, "description")),
                    ApplyChannel.ATS,
                    url != null ? url : JsonText.text(job, "url"),
                    null,
                    postedAt(JsonText.text(job, "published_on")),
                    JsonText.text(job, "employment_type")));
        }
        return postings;
    }

    @Override
    String externalId(String token, String jobId) {
        // Shortcodes are unique inside one account only.
        return token + ":" + jobId;
    }

    /**
     * {@code published_on} is a calendar date. A date before today is a safe upper bound on the age
     * (start of that day). A posting dated today could be minutes or hours old, and start of day
     * would wrongly push it out of the hot band, so it counts as undated: fresh on first sighting.
     */
    private Instant postedAt(String publishedOn) {
        Instant parsed = HtmlText.instant(publishedOn);
        if (parsed == null) {
            return null;
        }
        LocalDate today = clock.instant().atOffset(ZoneOffset.UTC).toLocalDate();
        return parsed.atOffset(ZoneOffset.UTC).toLocalDate().isBefore(today) ? parsed : null;
    }
}
