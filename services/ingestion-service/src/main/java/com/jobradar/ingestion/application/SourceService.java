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

    private final SourceStore sources;
    private final SourceRunStore runs;
    private final ConnectorRegistry connectors;
    private final SourceRunner runner;
    private final Clock clock;

    public SourceService(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors, SourceRunner runner,
            Clock clock) {
        this.sources = sources;
        this.runs = runs;
        this.connectors = connectors;
        this.runner = runner;
        this.clock = clock;
    }

    public List<SourceView> list() {
        Set<String> paused = sources.pausedKeys();
        Instant now = clock.instant();
        // Every page load asks for this list: one query for all the runs, not one per source.
        Map<String, SourceRun> latest = runs.latestOfAll();
        return sources.findAll().stream()
                .sorted(Comparator.comparing(SourceDefinition::key))
                .map(s -> {
                    boolean isPaused = paused.contains(s.key());
                    boolean configured = configured(s);
                    SourceRun last = latest.get(s.key());
                    return new SourceView(s, configured, last, isPaused,
                            SourceHealth.assess(s, isPaused, configured, last, now));
                })
                .toList();
    }

    /** One source as GET /sources shows it. */
    public SourceView view(String key) {
        SourceDefinition s = require(key);
        boolean isPaused = sources.pausedKeys().contains(key);
        boolean configured = configured(s);
        SourceRun last = runs.latest(key).orElse(null);
        return new SourceView(s, configured, last, isPaused, SourceHealth.assess(s, isPaused, configured, last, clock.instant()));
    }

    /** Switches a source off or back on; it keeps its run history either way. */
    public void setPaused(String key, boolean paused) {
        require(key);
        sources.setPaused(key, paused);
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
        return runner.start(source).orElseThrow(() -> ApiException.conflict("source-running", "Source already running",
                "source " + key + " is running now"));
    }

    private SourceDefinition require(String key) {
        return sources.findByKey(key).orElseThrow(() -> ApiException.notFound("Source", key));
    }

    private boolean configured(SourceDefinition source) {
        return connectors.find(source.type()).map(SourceConnector::configured).orElse(false);
    }
}
