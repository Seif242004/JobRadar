package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.SourceHealth;
import com.jobradar.ingestion.domain.SourceRun;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Source listing, run history and admin-triggered runs. */
@Service
public class SourceService {

    private static final Duration LISTING_TTL = Duration.ofMinutes(1);

    /** Longer than the slowest schedule (four days), so one missed run does not read as "not set up". */
    private static final Duration RUN_ELSEWHERE = Duration.ofDays(9);

    private record Listing(List<SourceView> sources, Instant readAt) {}

    private final SourceStore sources;
    private final SourceRunStore runs;
    private final ConnectorRegistry connectors;
    private final SourceRunner runner;
    private final Clock clock;
    private volatile Listing listing;

    public SourceService(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors, SourceRunner runner,
            Clock clock) {
        this.sources = sources;
        this.runs = runs;
        this.connectors = connectors;
        this.runner = runner;
        this.clock = clock;
    }

    /**
     * Every source with its last run. Each time someone opens the app it asks for this list, the same for
     * everybody and changed only when a source runs, so it is read from the database at most once a minute.
     */
    public List<SourceView> list() {
        Listing kept = listing;
        Instant now = clock.instant();
        if (kept == null || !now.isBefore(kept.readAt().plus(LISTING_TTL))) {
            kept = new Listing(read(now), now);
            listing = kept;
        }
        return kept.sources();
    }

    /** The next {@link #list()} reads again: a source was added, switched or started from here. */
    void changed() {
        listing = null;
    }

    private List<SourceView> read(Instant now) {
        Set<String> paused = sources.pausedKeys();
        // One query for all the runs, not one per source.
        Map<String, SourceRun> latest = runs.latestOfAll();
        return sources.findAll().stream()
                .sorted(Comparator.comparing(SourceDefinition::key))
                .map(s -> {
                    boolean isPaused = paused.contains(s.key());
                    SourceRun last = latest.get(s.key());
                    boolean configured = configured(s) || runElsewhere(last, now);
                    return new SourceView(s, configured, last, isPaused,
                            SourceHealth.assess(s, isPaused, configured, last, now));
                })
                .toList();
    }

    /** One source as GET /sources shows it. */
    public SourceView view(String key) {
        SourceDefinition s = require(key);
        boolean isPaused = sources.pausedKeys().contains(key);
        SourceRun last = runs.latest(key).orElse(null);
        Instant now = clock.instant();
        boolean configured = configured(s) || runElsewhere(last, now);
        return new SourceView(s, configured, last, isPaused, SourceHealth.assess(s, isPaused, configured, last, now));
    }

    /** Switches a source off or back on; it keeps its run history either way. */
    public void setPaused(String key, boolean paused) {
        require(key);
        sources.setPaused(key, paused);
        changed();
    }

    public CursorPage<SourceRun> runs(String key, String cursor, Integer requestedLimit) {
        require(key);
        int limit = CursorPage.limit(requestedLimit);
        Instant beforeStartedAt = null;
        UUID beforeId = null;
        if (cursor != null && !cursor.isBlank()) {
            String[] parts = CursorPage.decode(cursor).split("\\|", 2);
            try {
                beforeStartedAt = Instant.parse(parts[0]);
                beforeId = UUID.fromString(parts[1]);
            } catch (DateTimeParseException | IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
                throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
            }
        }
        List<SourceRun> rows = runs.list(key, beforeStartedAt, beforeId, limit);
        if (rows.size() <= limit) {
            return CursorPage.of(rows, null);
        }
        List<SourceRun> page = rows.subList(0, limit);
        SourceRun last = page.get(page.size() - 1);
        return CursorPage.of(page, CursorPage.encode(last.startedAt() + "|" + last.id()));
    }

    /**
     * Starts a run now, outside the schedule (a disabled source may be run by hand to try it). A
     * source backing off after a 429 is not called early, whoever asks.
     *
     * @return the new run's ID
     */
    public UUID trigger(String key) {
        SourceDefinition source = require(key);
        if (!configured(source)) {
            throw ApiException.conflict("source-not-configured", "Source not configured",
                    "source " + key + " has no connector or is missing its credentials");
        }
        if (source.blockedUntil() != null && clock.instant().isBefore(source.blockedUntil())) {
            throw ApiException.conflict("source-backing-off", "Source is rate limited",
                    "source " + key + " asked us to wait until " + source.blockedUntil());
        }
        UUID runId = runner.start(source).orElseThrow(() -> ApiException.conflict("source-running",
                "Source already running", "source " + key + " is running now"));
        changed();
        return runId;
    }

    private SourceDefinition require(String key) {
        return sources.findByKey(key).orElseThrow(() -> ApiException.notFound("Source", key));
    }

    /**
     * On the free deploy the hourly refresh reads the sources and holds their keys; the website's server has
     * none. A source with a recent run is set up there, whatever this process is missing.
     */
    private static boolean runElsewhere(SourceRun last, Instant now) {
        return last != null && last.startedAt().isAfter(now.minus(RUN_ELSEWHERE));
    }

    private boolean configured(SourceDefinition source) {
        return connectors.find(source.type()).map(SourceConnector::configured).orElse(false);
    }
}
