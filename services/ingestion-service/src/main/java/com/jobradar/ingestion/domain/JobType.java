package com.jobradar.ingestion.domain;

/** Employment type. {@code UNKNOWN} when neither the source nor the text says. */
public enum JobType {
    FULL_TIME,
    PART_TIME,
    INTERNSHIP,
    CONTRACT,
    UNKNOWN
}
