package com.jobradar.tailoring.application;

import java.time.Duration;

/**
 * Knobs of the use cases (built from {@code jobradar.tailoring.*} by the config layer).
 *
 * @param onDemandTimeout   how long {@code POST /cv-versions} waits before answering 202 with a PENDING version
 * @param pendingStaleAfter a PENDING version older than this belongs to a crashed run and no longer blocks a retry
 * @param atsCacheTtl       how long base CV scores are served from {@code ats_report} before being recomputed
 * @param idempotencyWindow how long an {@code Idempotency-Key} replays its first answer
 * @param maxMissingKeywords how many missing keywords a version and a report keep
 */
public record TailoringSettings(Duration onDemandTimeout, Duration pendingStaleAfter, Duration atsCacheTtl,
        Duration idempotencyWindow, int maxMissingKeywords) {

    public static TailoringSettings defaults() {
        return new TailoringSettings(Duration.ofSeconds(55), Duration.ofMinutes(10), Duration.ofHours(6),
                Duration.ofHours(24), 15);
    }
}
