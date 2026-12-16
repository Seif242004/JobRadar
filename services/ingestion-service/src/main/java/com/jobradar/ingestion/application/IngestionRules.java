package com.jobradar.ingestion.application;

import java.time.Duration;

/**
 * Tunables of the pipeline, bound from {@code jobradar.ingestion.rules}.
 *
 * @param dedupeWindow         how far back a same company + title + location match counts as the same job
 * @param closeAfterMissedRuns consecutive successful runs a posting may be missing from its board before it is closed
 * @param maxDescriptionChars  descriptions are cut to this length
 * @param leaseDuration        longest a run may hold its source; a crashed run's lease expires after this
 * @param staleAfter           an open posting no source has seen for this long is closed as stale. Boards
 *                             read in full close missing jobs after two runs; this catches the rest (job
 *                             boards read a page at a time, search APIs and alert emails), whose jobs are
 *                             otherwise never seen to disappear.
 */
public record IngestionRules(Duration dedupeWindow, int closeAfterMissedRuns, int maxDescriptionChars,
        Duration leaseDuration, Duration staleAfter) {

    public IngestionRules(Duration dedupeWindow, int closeAfterMissedRuns, int maxDescriptionChars,
            Duration leaseDuration) {
        this(dedupeWindow, closeAfterMissedRuns, maxDescriptionChars, leaseDuration, Duration.ofDays(30));
    }

    public static IngestionRules defaults() {
        return new IngestionRules(Duration.ofDays(14), 2, 20_000, Duration.ofMinutes(30), Duration.ofDays(30));
    }
}
