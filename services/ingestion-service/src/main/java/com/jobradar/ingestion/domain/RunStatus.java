package com.jobradar.ingestion.domain;

/** Outcome of one source run. */
public enum RunStatus {
    RUNNING,
    SUCCEEDED,
    FAILED,
    /** The source answered HTTP 429; it is not called again until its back-off has passed. */
    RATE_LIMITED
}
