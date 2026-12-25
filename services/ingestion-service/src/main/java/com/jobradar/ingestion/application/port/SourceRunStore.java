package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.domain.SourceRun;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The {@code source_run} history. */
public interface SourceRunStore {

    UUID start(String sourceKey, Instant startedAt);

    void finish(UUID runId, RunStatus status, Counts counts, String error, Instant finishedAt);

    int countSince(String sourceKey, Instant since);

    /** Runs of all the given sources started at or after {@code since}. */
    default int countSince(Collection<String> sourceKeys, Instant since) {
        return sourceKeys.stream().mapToInt(key -> countSince(key, since)).sum();
    }

    Optional<SourceRun> findById(UUID runId);

    Optional<SourceRun> latest(String sourceKey);

    /** The latest run of every source that ever ran, by source key, in one query. */
    Map<String, SourceRun> latestOfAll();

    /** Newest first; rows started before the cursor run (or all, when it is null); up to {@code limit + 1}. */
    List<SourceRun> list(String sourceKey, Instant beforeStartedAt, UUID beforeId, int limit);

    /** What a run fetched and changed. */
    record Counts(int fetched, int created, int updated, int closed) {
        public static final Counts NONE = new Counts(0, 0, 0, 0);
    }
}
