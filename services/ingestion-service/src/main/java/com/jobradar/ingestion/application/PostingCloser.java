package com.jobradar.ingestion.application;

import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Closes postings that are gone: missing from their board for consecutive successful runs (two by
 * default, so one flaky response never closes anything), past their stated deadline, or not seen by
 * any source for {@link IngestionRules#staleAfter()} (30 days by default), or whose apply page says
 * the job is closed ({@link ApplyLinkChecker}).
 */
@Service
public class PostingCloser {

    static final String DISAPPEARED = "disappeared";
    static final String STALE = "stale";
    static final String LINK_CLOSED = "link-closed";
    private static final int DEADLINE_BATCH = 500;
    private static final Logger log = LoggerFactory.getLogger(PostingCloser.class);

    private final PostingStore postings;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final int closeAfterMissedRuns;
    private final Duration staleAfter;

    public PostingCloser(PostingStore postings, ApplicationEventPublisher events, TransactionTemplate transaction,
            Clock clock, IngestionRules rules) {
        this.postings = postings;
        this.events = events;
        this.transaction = transaction;
        this.clock = clock;
        this.closeAfterMissedRuns = rules.closeAfterMissedRuns();
        this.staleAfter = rules.staleAfter();
    }

    /** After a successful complete run of {@code source}: counts misses and closes what missed too often. */
    public int closeMissing(SourceDefinition source, Instant runStartedAt) {
        Integer closed = transaction.execute(status -> {
            Instant now = clock.instant();
            int count = 0;
            for (UUID id : postings.recordMissedRun(source.key(), runStartedAt, closeAfterMissedRuns)) {
                count += close(id, now, DISAPPEARED) ? 1 : 0;
            }
            return count;
        });
        return Objects.requireNonNullElse(closed, 0);
    }

    /** Closes open postings whose deadline has passed. */
    public int closePastDeadline() {
        Instant now = clock.instant();
        List<UUID> due = postings.findOpenPastDeadline(now, DEADLINE_BATCH);
        int closed = 0;
        for (UUID id : due) {
            Boolean done = transaction.execute(status -> close(id, now, IngestionService.DEADLINE_PASSED));
            closed += Boolean.TRUE.equals(done) ? 1 : 0;
        }
        if (closed > 0) {
            log.info("Closed {} postings past their deadline", closed);
        }
        return closed;
    }

    /**
     * Closes open postings that no source has seen for {@code staleAfter}. A job board read a page at
     * a time, a search API or an alert email never shows a job disappearing, so without this its
     * postings would stay open for ever. Postings a user added by hand are left alone.
     */
    public int closeStale() {
        Instant now = clock.instant();
        List<UUID> stale = postings.findOpenNotSeenSince(now.minus(staleAfter), DEADLINE_BATCH);
        int closed = 0;
        for (UUID id : stale) {
            Boolean done = transaction.execute(status -> close(id, now, STALE));
            closed += Boolean.TRUE.equals(done) ? 1 : 0;
        }
        if (closed > 0) {
            log.info("Closed {} postings no source has seen for {}", closed, staleAfter);
        }
        return closed;
    }

    /** Closes a posting whose apply page says, check after check, that the job is closed. */
    public boolean closeLinkClosed(UUID id) {
        Instant now = clock.instant();
        return Boolean.TRUE.equals(transaction.execute(status -> close(id, now, LINK_CLOSED)));
    }

    private boolean close(UUID id, Instant now, String reason) {
        if (!postings.close(id, now, reason)) {
            return false;
        }
        events.publishEvent(new PostingClosed(id, reason));
        return true;
    }
}
