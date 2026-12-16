package com.jobradar.ingestion.infra.jdbc;

import static com.jobradar.ingestion.infra.jdbc.Sql.instant;
import static com.jobradar.ingestion.infra.jdbc.Sql.ts;

import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSourceStore implements SourceStore {

    private static final String COLUMNS =
            "key, type, config, (enabled and not paused) as enabled, schedule, rate_limit_per_minute, last_run_at, blocked_until";

    private final JdbcClient jdbc;
    private final JsonColumns json;

    JdbcSourceStore(JdbcClient jdbc, JsonColumns json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public List<SourceDefinition> findAll() {
        return jdbc.sql("select " + COLUMNS + " from source order by key").query((rs, n) -> map(rs)).list();
    }

    @Override
    public Optional<SourceDefinition> findByKey(String key) {
        return jdbc.sql("select " + COLUMNS + " from source where key = :key")
                .param("key", key)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public void upsert(SourceDefinition source) {
        jdbc.sql("""
                insert into source (key, type, config, enabled, schedule, rate_limit_per_minute)
                values (:key, :type, cast(:config as jsonb), :enabled, :schedule, :rate)
                on conflict (key) do update set type = excluded.type, config = excluded.config,
                    enabled = excluded.enabled, schedule = excluded.schedule,
                    rate_limit_per_minute = excluded.rate_limit_per_minute
                """)
                .param("key", source.key())
                .param("type", source.type())
                .param("config", json.write(source.config().values()))
                .param("enabled", source.enabled())
                .param("schedule", source.schedule())
                .param("rate", source.rateLimitPerMinute())
                .update();
    }

    @Override
    public boolean tryAcquireLease(String key, Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                update source set lease_until = :until, last_run_at = :now
                where key = :key and (lease_until is null or lease_until < :now)
                """)
                .param("key", key)
                .param("now", ts(now))
                .param("until", ts(leaseUntil))
                .update() == 1;
    }

    @Override
    public void releaseLease(String key) {
        jdbc.sql("update source set lease_until = null where key = :key").param("key", key).update();
    }

    @Override
    public void blockUntil(String key, Instant until) {
        jdbc.sql("update source set blocked_until = :until where key = :key")
                .param("key", key)
                .param("until", ts(until))
                .update();
    }

    @Override
    public void setPaused(String key, boolean paused) {
        jdbc.sql("update source set paused = :paused where key = :key")
                .param("key", key)
                .param("paused", paused)
                .update();
    }

    @Override
    public Set<String> pausedKeys() {
        return Set.copyOf(jdbc.sql("select key from source where paused").query(String.class).list());
    }

    private SourceDefinition map(ResultSet rs) throws SQLException {
        return new SourceDefinition(rs.getString("key"), rs.getString("type"),
                new SourceConfig(json.readMap(rs.getString("config"))), rs.getBoolean("enabled"),
                rs.getString("schedule"), rs.getInt("rate_limit_per_minute"), instant(rs, "last_run_at"),
                instant(rs, "blocked_until"));
    }
}
