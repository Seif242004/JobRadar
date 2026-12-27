package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.domain.SourceRun;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

/** Counts for the admin's Sources page. They change once an hour, so they are read at most every five minutes. */
@Service
public class SourceStatsService {

    private static final Duration KEPT_FOR = Duration.ofMinutes(5);

    private record Kept(SourceStats stats, Instant readAt) {}

    private final PostingStore postings;
    private final SourceRunStore runs;
    private final Clock clock;
    private volatile Kept kept;

    public SourceStatsService(PostingStore postings, SourceRunStore runs, Clock clock) {
        this.postings = postings;
        this.runs = runs;
        this.clock = clock;
    }

    public SourceStats stats() {
        Kept current = kept;
        Instant now = clock.instant();
        if (current == null || !now.isBefore(current.readAt().plus(KEPT_FOR))) {
            current = new Kept(read(now), now);
            kept = current;
        }
        return current.stats();
    }

    private SourceStats read(Instant now) {
        List<SourceStats.PerSource> bySource = postings.countOpenBySource(now.minus(Duration.ofDays(1)));
        return new SourceStats(
                runs.latestOfAll().values().stream().map(SourceRun::startedAt).max(Comparator.naturalOrder()).orElse(null),
                bySource.stream().mapToLong(SourceStats.PerSource::openJobs).sum(),
                bySource.stream().mapToLong(SourceStats.PerSource::newToday).sum(),
                bySource);
    }
}
