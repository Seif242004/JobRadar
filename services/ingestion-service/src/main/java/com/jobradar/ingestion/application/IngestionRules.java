package com.jobradar.ingestion.application;

import java.time.Duration;

/**
 * Tunables of the pipeline, bound from {@code jobradar.ingestion.rules}.
 *
 * @param dedupeWindow         how far back a same company + title + location match counts as the same job
 * @param closeAfterMissedRuns consecutive successful runs a posting may be missing from its board before it is closed
 * @param maxDescriptionChars  descriptions are cut to this length
 * @param leaseDuration        longest a run may hold its source; a crashed run's lease expires after this
 */
public record IngestionRules(Duration dedupeWindow, int closeAfterMissedRuns, int maxDescriptionChars,
        Duration leaseDuration) {

    public static IngestionRules defaults() {
        return new IngestionRules(Duration.ofDays(14), 2, 20_000, Duration.ofMinutes(30));
    }
}
