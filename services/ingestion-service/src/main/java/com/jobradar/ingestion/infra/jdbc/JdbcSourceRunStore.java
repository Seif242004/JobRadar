package com.jobradar.ingestion.infra.jdbc;

import static com.jobradar.ingestion.infra.jdbc.Sql.instant;
import static com.jobradar.ingestion.infra.jdbc.Sql.ts;

import com.jobradar.contracts.UuidV7;
import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.domain.SourceRun;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSourceRunStore implements SourceRunStore {

    private static final String COLUMNS =
            "id, source_key, started_at, finished_at, status, fetched, created, updated, closed, error";

    private final JdbcClient jdbc;
    private final Clock clock;

    JdbcSourceRunStore(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public UUID start(String sourceKey, Instant startedAt) {
        UUID id = UuidV7.next(clock);
        jdbc.sql("insert into source_run (id, source_key, started_at, status) values (:id, :key, :startedAt, :status)")
                .param("id", id)
                .param("key", sourceKey)
                .param("startedAt", ts(startedAt))
                .param("status", RunStatus.RUNNING.name())
                .update();
        return id;
    }

    @Override
    public void finish(UUID runId, RunStatus status, Counts counts, String error, Instant finishedAt) {
        jdbc.sql("""
                update source_run set status = :status, fetched = :fetched, created = :created, updated = :updated,
                    closed = :closed, error = :error, finished_at = :finishedAt
                where id = :id
                """)
                .param("id", runId)
                .param("status", status.name())
                .param("fetched", counts.fetched())
                .param("created", counts.created())
                .param("updated", counts.updated())
                .param("closed", counts.closed())
                .param("error", error)
                .param("finishedAt", ts(finishedAt))
                .update();
    }

    @Override
    public int countSince(String sourceKey, Instant since) {
        return jdbc.sql("select count(*) from source_run where source_key = :key and started_at >= :since")
                .param("key", sourceKey)
                .param("since", ts(since))
                .query(Integer.class)
                .single();
    }

    @Override
    public Optional<SourceRun> findById(UUID runId) {
        return jdbc.sql("select " + COLUMNS + " from source_run where id = :id")
                .param("id", runId)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public Optional<SourceRun> latest(String sourceKey) {
        return jdbc.sql("select " + COLUMNS + " from source_run where source_key = :key order by started_at desc, id desc limit 1")
                .param("key", sourceKey)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public Map<String, SourceRun> latestOfAll() {
        return jdbc.sql("select distinct on (source_key) " + COLUMNS
                        + " from source_run order by source_key, started_at desc, id desc")
                .query((rs, n) -> map(rs))
                .list().stream()
                .collect(Collectors.toMap(SourceRun::sourceKey, run -> run));
    }

    @Override
    public List<SourceRun> list(String sourceKey, Instant beforeStartedAt, UUID beforeId, int limit) {
        String cursor = beforeStartedAt != null && beforeId != null ? " and (started_at, id) < (:before, :beforeId)" : "";
        JdbcClient.StatementSpec spec = jdbc.sql("select " + COLUMNS + " from source_run where source_key = :key" + cursor
                        + " order by started_at desc, id desc limit :limit")
                .param("key", sourceKey)
                .param("limit", limit + 1);
        if (!cursor.isEmpty()) {
            spec = spec.param("before", ts(beforeStartedAt)).param("beforeId", beforeId);
        }
        return spec.query((rs, n) -> map(rs)).list();
    }

    private static SourceRun map(ResultSet rs) throws SQLException {
        return new SourceRun(rs.getObject("id", UUID.class), rs.getString("source_key"), instant(rs, "started_at"),
                instant(rs, "finished_at"), Sql.enumOr(RunStatus.class, rs.getString("status"), RunStatus.FAILED),
                rs.getInt("fetched"), rs.getInt("created"), rs.getInt("updated"), rs.getInt("closed"),
                rs.getString("error"));
    }
}
