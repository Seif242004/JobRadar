package com.jobradar.contracts;

/**
 * Kafka topic names. One topic per aggregate keeps per-aggregate ordering; consumers filter on the
 * envelope's {@code type} (docs/v2/05-events.md).
 */
public final class Topics {

    public static final String USER = "jobradar.user.v1";
    public static final String PROFILE = "jobradar.profile.v1";
    public static final String POSTING = "jobradar.posting.v1";
    public static final String MATCH = "jobradar.match.v1";
    public static final String FEEDBACK = "jobradar.feedback.v1";
    public static final String CV = "jobradar.cv.v1";
    public static final String APPLICATION = "jobradar.application.v1";

    /** Suffix Spring Kafka's dead-letter recoverer appends after the retries are spent. */
    public static final String DEAD_LETTER_SUFFIX = ".dlt";

    private Topics() {}
}
