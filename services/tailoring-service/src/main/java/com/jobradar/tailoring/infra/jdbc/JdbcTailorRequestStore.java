package com.jobradar.tailoring.infra.jdbc;

import com.jobradar.tailoring.application.port.TailorRequestStore;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTailorRequestStore implements TailorRequestStore {

    private final JdbcClient jdbc;

    JdbcTailorRequestStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Stored> find(UUID userId, String key, Instant since) {
        return jdbc.sql("""
                select request_hash, cv_version_id from tailor_request
                 where user_id = :user and idempotency_key = :key and created_at >= :since
                """)
                .param("user", userId)
                .param("key", key)
                .param("since", Sql.ts(since))
                .query((rs, row) -> new Stored(rs.getString("request_hash"), rs.getObject("cv_version_id", UUID.class)))
                .optional();
    }

    @Override
    public boolean save(UUID userId, String key, Stored stored, Instant at, Instant replaceBefore) {
        // Inserts, or takes over a row older than the replay window; a newer row is left alone and
        // reported, because it belongs to a request that is still replayable.
        int rows = jdbc.sql("""
                insert into tailor_request (user_id, idempotency_key, request_hash, cv_version_id, created_at)
                values (:user, :key, :hash, :version, :at)
                on conflict (user_id, idempotency_key) do update
                   set request_hash = excluded.request_hash, cv_version_id = excluded.cv_version_id,
                       created_at = excluded.created_at
                 where tailor_request.created_at < :replaceBefore
                """)
                .param("user", userId)
                .param("key", key)
                .param("hash", stored.requestHash())
                .param("version", stored.cvVersionId())
                .param("at", Sql.ts(at))
                .param("replaceBefore", Sql.ts(replaceBefore))
                .update();
        return rows == 1;
    }

    @Override
    public int deleteByUser(UUID userId) {
        return jdbc.sql("delete from tailor_request where user_id = :user").param("user", userId).update();
    }
}
