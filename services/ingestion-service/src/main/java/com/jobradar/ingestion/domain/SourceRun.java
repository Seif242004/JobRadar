package com.jobradar.ingestion.domain;

import java.time.Instant;
import java.util.UUID;

/** One row of {@code source_run}: what a run fetched and changed. */
public record SourceRun(
        UUID id,
        String sourceKey,
        Instant startedAt,
        Instant finishedAt,
        RunStatus status,
        int fetched,
        int created,
        int updated,
        int closed,
        String error) {}
