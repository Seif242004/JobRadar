package com.jobradar.ingestion.application;

import java.time.Instant;
import java.util.List;

/**
 * What each source brings, for the admin's Sources page.
 *
 * @param lastRefreshAt when any source last ran, or null before the first run
 * @param openJobs      open jobs in the catalog, manual ones included
 * @param newToday      jobs first seen in the last 24 hours
 */
public record SourceStats(Instant lastRefreshAt, long openJobs, long newToday, List<PerSource> sources) {

    /** Open and new jobs of one source; {@code key} is null for jobs people added by hand. */
    public record PerSource(String key, long openJobs, long newToday) {}
}
