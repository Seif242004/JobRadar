package com.jobradar.ingestion.api;

import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.domain.SourceRun;
import java.time.Instant;
import java.util.UUID;

public record SourceRunResponse(UUID id, String sourceKey, Instant startedAt, Instant finishedAt, RunStatus status,
        int fetched, int created, int updated, int closed, String error) {

    static SourceRunResponse of(SourceRun run) {
        return new SourceRunResponse(run.id(), run.sourceKey(), run.startedAt(), run.finishedAt(), run.status(),
                run.fetched(), run.created(), run.updated(), run.closed(), run.error());
    }
}
