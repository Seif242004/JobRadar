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
 *
 * <p>Two extras on top of each source's own schedule:
 * <ul>
 *   <li><b>Jitter:</b> an interval schedule waits an extra, fixed share of its interval (up to
 *       {@code jitterFraction}), derived from the source key, so twenty sources on PT1H spread over
 *       the hour instead of starting in the same tick.</li>
 *   <li><b>Shared monthly budget:</b> sources whose config has the same {@code budgetGroup} share
 *       {@code budgetPerMonth} requests in any rolling 30 days. Each run costs its {@code pages}
 *       (default 1). JSearch's free plan uses this, see docs/v2/18-job-sources.md.</li>
 * </ul>
 */
public class SourceScheduler {

    private static final Logger log = LoggerFactory.getLogger(SourceScheduler.class);

    private final SourceStore sources;
    private final SourceRunStore runs;
    private final ConnectorRegistry connectors;
    private final SourceRunner runner;
    private final PostingCloser closer;
    private final Clock clock;
    private final double jitterFraction;
    private final Duration earlyStart;

    public SourceScheduler(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors, SourceRunner runner,
            PostingCloser closer, Clock clock) {
        this(sources, runs, connectors, runner, closer, clock, 0);
    }

    /** @param jitterFraction largest extra wait as a share of an interval schedule, 0 to 0.5 */
    public SourceScheduler(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors, SourceRunner runner,
            PostingCloser closer, Clock clock, double jitterFraction) {
        this(sources, runs, connectors, runner, closer, clock, jitterFraction, Duration.ZERO);
    }

    /** @param earlyStart how much earlier than its schedule a source may start (zero or more) */
    public SourceScheduler(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors, SourceRunner runner,
            PostingCloser closer, Clock clock, double jitterFraction, Duration earlyStart) {
        if (earlyStart == null || earlyStart.isNegative()) {
            throw new IllegalArgumentException("early start must be zero or more: " + earlyStart);
        }
        this.earlyStart = earlyStart;
        if (jitterFraction < 0 || jitterFraction > 0.5) {
            throw new IllegalArgumentException("jitter fraction must be between 0 and 0.5: " + jitterFraction);
        }
        this.jitterFraction = jitterFraction;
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
            closer.closeStale();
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
        SourceSchedule schedule = SourceSchedule.parse(source.schedule());
        // Only the schedule is checked early; the daily cap, a block and the budget use the real time.
        Instant scheduleNow = now.plus(earlyStart);
        if (source.blockedUntil() != null && now.isBefore(source.blockedUntil())) {
            return false;
        }
        if (!RunPolicy.isDue(schedule, source.lastRunAt(), runsLastDay, maxRunsPerDay, source.blockedUntil(),
                jitter(source.key(), schedule), scheduleNow)) {
            return false;
        }
        return withinBudget(source, now);
    }

    /** A fixed wait between 0 and {@code jitterFraction} of the interval, the same for a source on every tick. */
    Duration jitter(String key, SourceSchedule schedule) {
        if (jitterFraction == 0 || !(schedule instanceof SourceSchedule.Interval(Duration every))) {
            return Duration.ZERO;
        }
        double share = Math.floorMod(key.hashCode(), 1000) / 1000.0;
        return Duration.ofMillis((long) (every.toMillis() * jitterFraction * share));
    }

    /** False when the source's budget group has used its requests for the last 30 days. */
    boolean withinBudget(SourceDefinition source, Instant now) {
        String group = source.config().string("budgetGroup", "");
        int budget = source.config().integer("budgetPerMonth", 0);
        if (group.isBlank() || budget <= 0) {
            return true;
        }
        Instant since = now.minus(Duration.ofDays(30));
        int used = 0;
        for (SourceDefinition member : sources.findAll()) {
            if (group.equals(member.config().string("budgetGroup", ""))) {
                used += runs.countSince(member.key(), since) * pages(member);
            }
        }
        boolean within = used + pages(source) <= budget;
        if (!within) {
            log.debug("Source {} waits: budget group {} used {} of {} requests in 30 days", source.key(), group, used,
                    budget);
        }
        return within;
    }

    private static int pages(SourceDefinition source) {
        return Math.max(1, source.config().integer("pages", 1));
    }
}
