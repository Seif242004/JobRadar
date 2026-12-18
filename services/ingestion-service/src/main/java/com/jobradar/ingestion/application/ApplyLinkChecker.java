package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.ApplyLinkProbe;
import com.jobradar.ingestion.application.port.ApplyLinkProbe.LinkState;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.application.port.PostingStore.LinkToCheck;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hides jobs whose apply page has closed. Company boards are left out: each of their runs lists the
 * whole board, so {@link PostingCloser#closeMissing} already closes what disappears. Search APIs,
 * remote boards and alert emails never show a job going away, so their postings get this check: a
 * small batch per sweep, each link looked at again every {@code recheckAfter}.
 *
 * <p>One look is never enough to close a job: a page must say it is gone on {@code missesToClose}
 * checks in a row, at least {@code retryAfter} apart. A page that cannot be read (robots.txt says no,
 * a 403, 429, 5xx or a timeout) changes nothing.
 */
public class ApplyLinkChecker {

    private static final Logger log = LoggerFactory.getLogger(ApplyLinkChecker.class);

    private final PostingStore postings;
    private final ApplyLinkProbe probe;
    private final ConnectorRegistry connectors;
    private final PostingCloser closer;
    private final Clock clock;
    private final int batch;
    private final Duration recheckAfter;
    private final Duration retryAfter;
    private final int missesToClose;

    public ApplyLinkChecker(PostingStore postings, ApplyLinkProbe probe, ConnectorRegistry connectors,
            PostingCloser closer, Clock clock, int batch, Duration recheckAfter, Duration retryAfter, int missesToClose) {
        if (batch < 1 || missesToClose < 1) {
            throw new IllegalArgumentException("batch and misses to close must be at least 1");
        }
        this.postings = postings;
        this.probe = probe;
        this.connectors = connectors;
        this.closer = closer;
        this.clock = clock;
        this.batch = batch;
        this.recheckAfter = recheckAfter;
        this.retryAfter = retryAfter;
        this.missesToClose = missesToClose;
    }

    /** Checks one batch of due apply links. @return how many postings it closed */
    public int checkBatch() {
        Instant now = clock.instant();
        int closed = 0;
        int open = 0;
        int unknown = 0;
        for (LinkToCheck link : postings.findLinksToCheck(connectors.completeListingTypes(), now.minus(recheckAfter),
                now.minus(retryAfter), batch)) {
            LinkState state = look(link.applyUrl());
            Instant checkedAt = clock.instant();
            switch (state) {
                case OPEN -> {
                    postings.recordLinkCheck(link.id(), checkedAt, 0);
                    open++;
                }
                case UNKNOWN -> {
                    postings.recordLinkCheck(link.id(), checkedAt, link.misses());
                    unknown++;
                }
                case GONE -> {
                    int misses = link.misses() + 1;
                    postings.recordLinkCheck(link.id(), checkedAt, misses);
                    if (misses >= missesToClose && closer.closeLinkClosed(link.id())) {
                        closed++;
                    }
                }
            }
        }
        if (closed + open + unknown > 0) {
            log.info("Apply-link check: {} open, {} closed, {} could not be read", open, closed, unknown);
        }
        return closed;
    }

    private LinkState look(String applyUrl) {
        try {
            return probe.check(URI.create(applyUrl.strip()));
        } catch (RuntimeException e) {
            // A malformed stored link or an unexpected failure: say nothing about the job.
            return LinkState.UNKNOWN;
        }
    }
}
