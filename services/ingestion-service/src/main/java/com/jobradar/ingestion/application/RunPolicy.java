package com.jobradar.ingestion.application;

import java.time.Duration;
import java.time.Instant;

/** Decides whether a source may be called now. Pure, so the limits are unit-tested directly. */
public final class RunPolicy {

    private RunPolicy() {}

    /**
     * @param lastRunAt     start of the source's latest run (failed runs count), or null when it never ran
     * @param runsLast24h   runs started in the last 24 hours, failed ones included
     * @param maxRunsPerDay most runs in any 24 hours; 0 for no daily cap (Remotive allows 4)
     * @param blockedUntil  end of a back-off the source asked for (HTTP 429), or null
     */
    public static boolean isDue(SourceSchedule schedule, Instant lastRunAt, int runsLast24h, int maxRunsPerDay,
            Instant blockedUntil, Instant now) {
        return isDue(schedule, lastRunAt, runsLast24h, maxRunsPerDay, blockedUntil, Duration.ZERO, now);
    }

    /**
     * @param jitter a fixed extra wait added to the schedule, different per source, so sources on the
     *               same interval do not all start in the same tick
     */
    public static boolean isDue(SourceSchedule schedule, Instant lastRunAt, int runsLast24h, int maxRunsPerDay,
            Instant blockedUntil, Duration jitter, Instant now) {
        if (blockedUntil != null && now.isBefore(blockedUntil)) {
            return false;
        }
        if (maxRunsPerDay > 0 && runsLast24h >= maxRunsPerDay) {
            return false;
        }
        return lastRunAt == null || !now.isBefore(schedule.nextAfter(lastRunAt).plus(jitter));
    }
}
