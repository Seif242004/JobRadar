package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * The dispatcher: a short fixed tick asks {@link RunPolicy} whether each enabled source is due by
 * its own schedule, back-off and daily cap, and starts the due ones. Run history lives in the
 * database, so a restart or a second replica cannot exceed a source's limits. Registered only when
 * {@code jobradar.ingestion.scheduling.enabled=true}.
 */
public class SourceScheduler {

    private static final Logger log = LoggerFactory.getLogger(SourceScheduler.class);

    private final SourceStore sources;
    private final SourceRunStore runs;
    private final ConnectorRegistry connectors;
    private final SourceRunner runner;
    private final PostingCloser closer;
    private final Clock clock;

    public SourceScheduler(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors, SourceRunner runner,
            PostingCloser closer, Clock clock) {
        this.sources = sources;
        this.runs = runs;
        this.connectors = connectors;
        this.runner = runner;
        this.closer = closer;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${jobradar.ingestion.scheduling.initial-delay:PT20S}",
            fixedDelayString = "${jobradar.ingestion.scheduling.tick:PT30S}")
    public void tick() {
        for (SourceDefinition source : sources.findAll()) {
            try {
                if (isDue(source)) {
                    runner.start(source);
                }
            } catch (RuntimeException e) {
                // For example a bad schedule or the database being down: the next tick retries.
                log.warn("Scheduling source {} failed: {}", source.key(), e.getMessage());
            }
        }
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "${jobradar.ingestion.scheduling.deadline-sweep:PT15M}")
    public void sweepDeadlines() {
        try {
            closer.closePastDeadline();
        } catch (RuntimeException e) {
            log.warn("Deadline sweep failed", e);
        }
    }

    boolean isDue(SourceDefinition source) {
        if (!source.enabled()) {
            return false;
        }
        boolean configured = connectors.find(source.type()).map(c -> c.configured()).orElse(false);
        if (!configured) {
            return false;
        }
        Instant now = clock.instant();
        int maxRunsPerDay = source.config().integer("maxRunsPerDay", 0);
        int runsLastDay = maxRunsPerDay > 0 ? runs.countSince(source.key(), now.minus(Duration.ofDays(1))) : 0;
        return RunPolicy.isDue(SourceSchedule.parse(source.schedule()), source.lastRunAt(), runsLastDay, maxRunsPerDay,
                source.blockedUntil(), now);
    }
}
