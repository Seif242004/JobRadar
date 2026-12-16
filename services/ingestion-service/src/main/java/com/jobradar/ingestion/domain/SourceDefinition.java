package com.jobradar.ingestion.domain;

import java.time.Instant;

/**
 * One configured source: a connector type plus its settings, for example the Greenhouse board of
 * one company or the Workable search for one country.
 *
 * @param key                stable identifier, {@code <type>:<name>} by convention ({@code greenhouse:gitlab})
 * @param type               connector type
 * @param schedule           an ISO-8601 interval ({@code PT15M}) or a Spring cron expression
 * @param rateLimitPerMinute most requests per minute to the source's host
 * @param lastRunAt          start of the latest run, failed ones included
 * @param blockedUntil       end of a back-off the source asked for with HTTP 429
 */
public record SourceDefinition(
        String key,
        String type,
        SourceConfig config,
        boolean enabled,
        String schedule,
        int rateLimitPerMinute,
        Instant lastRunAt,
        Instant blockedUntil) {

    public SourceDefinition {
        config = config == null ? SourceConfig.EMPTY : config;
    }
}
