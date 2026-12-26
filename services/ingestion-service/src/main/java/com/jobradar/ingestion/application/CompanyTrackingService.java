package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.CareersBoard;
import com.jobradar.ingestion.application.port.CareersPage;
import com.jobradar.ingestion.application.port.PostingPageReader;
import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * "Track a company": finds the ATS board behind a careers page and adds it as a source, so every
 * job the company posts there arrives on its own. The board is read through the ATS's public job
 * API, the same way as the seeded companies.
 */
@Service
public class CompanyTrackingService {

    /** How often a tracked board is read: often enough for fresh jobs, light on the ATS. */
    static final String SCHEDULE = "PT6H";
    static final int RATE_LIMIT_PER_MINUTE = 4;
    /** A ceiling on what users can add, so one account cannot fill the scheduler. */
    static final int MAX_TRACKED = 200;
    static final String TRACKED_BY = "trackedBy";
    static final String CONTACT_EMAILS = "contactEmails";

    private final PostingPageReader pages;
    private final SourceStore sources;
    private final SourceService service;

    public CompanyTrackingService(PostingPageReader pages, SourceStore sources, SourceService service) {
        this.pages = pages;
        this.sources = sources;
        this.service = service;
    }

    public record Tracked(SourceView source, boolean created) {}

    public Tracked track(UUID userId, String careersUrl, String companyName) {
        URI url = parse(careersUrl);
        CareersPage page = pages.inspectCareersPage(url);
        CareersBoard board = page.board().orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                "no-careers-board", "No job board found",
                "this page does not link to a Greenhouse, Lever, Ashby, Workable, SmartRecruiters, Recruitee, Breezy or "
                        + "Personio board; add single jobs with Add a job instead"
                        + (page.contactEmails().isEmpty() ? ""
                                : ". The page lists these addresses for applicants: "
                                        + String.join(", ", page.contactEmails()))));
        String key = board.sourceType() + ":" + board.boardToken().toLowerCase(Locale.ROOT);
        if (sources.findByKey(key).isPresent()) {
            return new Tracked(service.view(key), false);
        }
        long tracked = sources.findAll().stream().filter(s -> s.config().values().containsKey(TRACKED_BY)).count();
        if (tracked >= MAX_TRACKED) {
            throw ApiException.conflict("too-many-tracked", "Too many tracked companies",
                    "this server already tracks " + MAX_TRACKED + " companies");
        }
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("boardToken", board.boardToken());
        config.put("companyName", companyName == null || companyName.isBlank() ? board.boardToken() : companyName.strip());
        config.put(TRACKED_BY, userId.toString());
        config.put("careersPage", url.toString());
        if (!page.contactEmails().isEmpty()) {
            config.put(CONTACT_EMAILS, page.contactEmails());
        }
        sources.upsert(new SourceDefinition(key, board.sourceType(), new SourceConfig(config), true, SCHEDULE,
                RATE_LIMIT_PER_MINUTE, null, null));
        service.changed();
        startFirstRead(key);
        return new Tracked(service.view(key), true);
    }

    /** The first read starts now, so the company's jobs show up within minutes, not hours. */
    private void startFirstRead(String key) {
        try {
            service.trigger(key);
        } catch (ApiException e) {
            // Already running or backing off: the schedule picks it up.
        }
    }

    static URI parse(String value) {
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest("invalid-request", "Invalid request", "url is required");
        }
        try {
            URI uri = new URI(value.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null) {
                throw ApiException.badRequest("invalid-request", "Invalid request", "url must be an http(s) link");
            }
            return uri;
        } catch (URISyntaxException e) {
            throw ApiException.badRequest("invalid-request", "Invalid request", "url is not a valid link");
        }
    }
}
