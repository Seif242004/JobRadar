package com.jobradar.ingestion.domain;

/** Outcome of one source run. */
public enum RunStatus {
    RUNNING,
    SUCCEEDED,
    FAILED,
    /** The source answered HTTP 429; it is not called again until its back-off has passed. */
    RATE_LIMITED,
    /** The site refused automated reading (403, 503 or a human check); paused for hours, never worked around. */
    BLOCKED
}
