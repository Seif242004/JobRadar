package com.jobradar.ingestion.domain;

import java.time.Instant;

/**
 * How a source is doing, in the words the Sources page shows. Derived on read from the source's
 * flags and its latest run, so it never drifts from the run history.
 */
public enum SourceHealth {
    /** Switched off in configuration for this environment. */
    OFF,
    /** Switched off by an admin on the Sources page. */
    PAUSED,
    /** Its connector needs a credential that is not set (for example an API key). */
    NEEDS_SETUP,
    /** Enabled and set up, but it has not run yet. */
    WAITING,
    /** The latest run finished cleanly. */
    OK,
    /** The latest run finished, but some postings could not be stored. */
    PARTIAL,
    /** The site asked us to slow down (HTTP 429); waiting out its back-off. */
    BACKING_OFF,
    /** The site refused automated reading (403, 503 or a human check); left alone for a while. */
    BLOCKED_BY_SITE,
    /** The latest run failed. */
    FAILING;

    public static SourceHealth assess(SourceDefinition source, boolean paused, boolean configured, SourceRun lastRun,
            Instant now) {
        if (paused) {
            return PAUSED;
        }
        if (!source.enabled()) {
            return OFF;
        }
        if (!configured) {
            return NEEDS_SETUP;
        }
        boolean backingOff = source.blockedUntil() != null && now.isBefore(source.blockedUntil());
        if (lastRun == null) {
            return backingOff ? BACKING_OFF : WAITING;
        }
        return switch (lastRun.status()) {
            case BLOCKED -> backingOff ? BLOCKED_BY_SITE : WAITING;
            case RATE_LIMITED -> backingOff ? BACKING_OFF : WAITING;
            case FAILED -> FAILING;
            case SUCCEEDED -> lastRun.error() == null ? OK : PARTIAL;
            case RUNNING -> OK;
        };
    }
}
