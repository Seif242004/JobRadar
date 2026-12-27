package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceBlockedException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Runs one source: takes its lease (one run at a time per source, across replicas), records a
 * {@code source_run}, fetches, ingests, closes what disappeared, and records the outcome. Runs
 * execute on virtual threads, so a slow board never holds up the others.
 */
@Service
public class SourceRunner {

    private static final int MAX_ERROR_CHARS = 1000;
    private static final Logger log = LoggerFactory.getLogger(SourceRunner.class);

    private final SourceStore sources;
    private final SourceRunStore runs;
    private final ConnectorRegistry connectors;
    private final IngestionService ingestion;
    private final PostingCloser closer;
    private final Clock clock;
    private final IngestionRules rules;
    private final Executor executor;

    public SourceRunner(SourceStore sources, SourceRunStore runs, ConnectorRegistry connectors,
            IngestionService ingestion, PostingCloser closer, Clock clock, IngestionRules rules,
            @Qualifier("sourceRunExecutor") Executor executor) {
        this.sources = sources;
        this.runs = runs;
        this.connectors = connectors;
        this.ingestion = ingestion;
        this.closer = closer;
        this.clock = clock;
        this.rules = rules;
        this.executor = executor;
    }

    /**
     * Starts a run in the background. Returns the run's ID, or empty when the source is already
     * running somewhere.
     */
    public Optional<UUID> start(SourceDefinition source) {
        Instant startedAt = clock.instant();
        if (!sources.tryAcquireLease(source.key(), startedAt, startedAt.plus(rules.leaseDuration()))) {
            return Optional.empty();
        }
        UUID runId;
        try {
            runId = runs.start(source.key(), startedAt);
        } catch (RuntimeException e) {
            sources.releaseLease(source.key());
            throw e;
        }
        try {
            executor.execute(() -> execute(source, runId, startedAt));
        } catch (RuntimeException e) {
            // The executor refused the task (shutting down): the run never started.
            runs.finish(runId, RunStatus.FAILED, SourceRunStore.Counts.NONE, "not started: " + e.getMessage(), clock.instant());
            sources.releaseLease(source.key());
            throw e;
        }
        return Optional.of(runId);
    }

    /** The body of a run; the lease is held by the caller and released here. */
    void execute(SourceDefinition source, UUID runId, Instant startedAt) {
        try {
            SourceConnector connector = connectors.find(source.type())
                    .orElseThrow(() -> new IllegalStateException("no connector for source type '" + source.type() + "'"));
            List<RawPosting> fetched = recent(connector.fetch(source), source.config().integer("maxAgeDays", 0));
            BatchResult result = ingestion.ingest(source, fetched, connector.completeListing());
            // A run where some postings failed to store must not close them for being "missing".
            int closed = connector.completeListing() && result.errors() == 0 ? closer.closeMissing(source, startedAt) : 0;
            String error = result.errors() == 0 ? null
                    : result.errors() + " postings failed; first: " + result.firstError();
            runs.finish(runId, RunStatus.SUCCEEDED,
                    new SourceRunStore.Counts(result.fetched(), result.created(), result.updated(), closed),
                    truncate(error), clock.instant());
            log.info("Source {}: fetched={} created={} updated={} duplicates={} closed={} errors={}", source.key(),
                    result.fetched(), result.created(), result.updated(), result.duplicates(), closed, result.errors());
        } catch (SourceBlockedException e) {
            Instant until = clock.instant().plus(e.retryAfter());
            sources.blockUntil(source.key(), until);
            runs.finish(runId, RunStatus.BLOCKED, SourceRunStore.Counts.NONE,
                    truncate(e.getMessage() + "; not called again before " + until), clock.instant());
            log.warn("Source {} was refused by the site; leaving it alone for {}", source.key(), e.retryAfter());
        } catch (SourceRateLimitedException e) {
            Instant until = clock.instant().plus(e.retryAfter());
            sources.blockUntil(source.key(), until);
            runs.finish(runId, RunStatus.RATE_LIMITED, SourceRunStore.Counts.NONE,
                    "rate limited; not called again before " + until, clock.instant());
            log.warn("Source {} is rate limited; backing off for {}", source.key(), e.retryAfter());
        } catch (RuntimeException e) {
            runs.finish(runId, RunStatus.FAILED, SourceRunStore.Counts.NONE,
                    truncate(e.getClass().getSimpleName() + ": " + e.getMessage()), clock.instant());
            log.warn("Source {} run failed", source.key(), e);
        } finally {
            sources.releaseLease(source.key());
        }
    }

    /**
     * A big employer's site keeps a job open for a year or two, and nobody can ask for one older than a year: with
     * {@code maxAgeDays} in a source's config, a job published longer ago is not stored. An undated one is kept.
     */
    private List<RawPosting> recent(List<RawPosting> postings, int maxAgeDays) {
        if (maxAgeDays <= 0) {
            return postings;
        }
        Instant oldest = clock.instant().minus(Duration.ofDays(maxAgeDays));
        return postings.stream().filter(p -> p.postedAt() == null || p.postedAt().isAfter(oldest)).toList();
    }

    private static String truncate(String text) {
        return text == null || text.length() <= MAX_ERROR_CHARS ? text : text.substring(0, MAX_ERROR_CHARS);
    }
}
