package com.jobradar.ingestion.domain;

/** Seniority read from a posting's title and text. Matching filters on it against the user's preferred levels. */
public enum Level {
    INTERN,
    JUNIOR,
    MID,
    SENIOR,
    LEAD,
    UNKNOWN
}
