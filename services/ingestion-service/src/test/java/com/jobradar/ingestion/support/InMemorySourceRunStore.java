package com.jobradar.ingestion.support;

import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.domain.SourceRun;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class InMemorySourceRunStore implements SourceRunStore {

    private final Map<UUID, SourceRun> rows = new LinkedHashMap<>();

    public List<SourceRun> all() {
        return List.copyOf(rows.values());
    }

    public void add(SourceRun run) {
        rows.put(run.id(), run);
    }

    @Override
    public UUID start(String sourceKey, Instant startedAt) {
        UUID id = UUID.randomUUID();
        rows.put(id, new SourceRun(id, sourceKey, startedAt, null, RunStatus.RUNNING, 0, 0, 0, 0, null));
        return id;
    }

    @Override
    public void finish(UUID runId, RunStatus status, Counts counts, String error, Instant finishedAt) {
        SourceRun r = rows.get(runId);
        rows.put(runId, new SourceRun(runId, r.sourceKey(), r.startedAt(), finishedAt, status, counts.fetched(),
                counts.created(), counts.updated(), counts.closed(), error));
    }

    @Override
    public int countSince(String sourceKey, Instant since) {
        return (int) rows.values().stream()
                .filter(r -> r.sourceKey().equals(sourceKey) && !r.startedAt().isBefore(since))
                .count();
    }

    @Override
    public Optional<SourceRun> findById(UUID runId) {
        return Optional.ofNullable(rows.get(runId));
    }

    @Override
    public Optional<SourceRun> latest(String sourceKey) {
        return newestFirst(sourceKey).stream().findFirst();
    }

    @Override
    public Map<String, SourceRun> latestOfAll() {
        Map<String, SourceRun> latest = new LinkedHashMap<>();
        rows.values().forEach(r -> latest.put(r.sourceKey(), newestFirst(r.sourceKey()).getFirst()));
        return latest;
    }

    @Override
    public List<SourceRun> list(String sourceKey, Instant beforeStartedAt, UUID beforeId, int limit) {
        return newestFirst(sourceKey).stream()
                .filter(r -> beforeStartedAt == null || r.startedAt().isBefore(beforeStartedAt)
                        || (r.startedAt().equals(beforeStartedAt) && r.id().compareTo(beforeId) < 0))
                .limit(limit + 1L)
                .toList();
    }

    private List<SourceRun> newestFirst(String sourceKey) {
        return rows.values().stream()
                .filter(r -> r.sourceKey().equals(sourceKey))
                .sorted(Comparator.comparing(SourceRun::startedAt).thenComparing(SourceRun::id).reversed())
                .toList();
    }
}
