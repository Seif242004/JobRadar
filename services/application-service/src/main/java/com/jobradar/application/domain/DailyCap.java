package com.jobradar.application.domain;

import java.time.Instant;
import java.time.ZoneId;

/**
 * The most applications a user may approve for sending in one local day (guardrail: no mass
 * mailing in the user's name). The day starts at midnight in {@code zone}, Africa/Cairo by default,
 * so the count resets at the user's midnight rather than UTC's.
 *
 * @param limit approvals that send per day, at least 1
 * @param zone  the time zone whose midnight starts a new day
 */
public record DailyCap(int limit, ZoneId zone) {

    public static final int DEFAULT_LIMIT = 10;
    public static final int MAX_LIMIT = 100;

    public DailyCap {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("daily cap must be between 1 and " + MAX_LIMIT + ", was " + limit);
        }
    }

    /** Profile values out of range (or missing) fall back to the default instead of failing an approval. */
    public static DailyCap of(Integer limit, ZoneId zone) {
        return new DailyCap(limit == null || limit < 1 || limit > MAX_LIMIT ? DEFAULT_LIMIT : limit, zone);
    }

    /** Local midnight that started the day {@code now} falls in. */
    public Instant dayStart(Instant now) {
        return now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant();
    }

    /** The next local midnight, when the count resets. Uses the calendar, so DST days are not 24 hours. */
    public Instant nextReset(Instant now) {
        return now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
    }

    public boolean allowsAnother(long usedToday) {
        return usedToday < limit;
    }

    public long remaining(long usedToday) {
        return Math.max(0, limit - usedToday);
    }
}
