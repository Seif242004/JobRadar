package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.IdempotencyStore;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIdempotencyStore implements IdempotencyStore {

    private final JdbcClient jdbc;

    JdbcIdempotencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean begin(UUID userId, String key, String requestHash, Instant now) {
        return jdbc.sql("""
                insert into idempotency_key (user_id, idempotency_key, request_hash, created_at)
                values (:userId, :key, :hash, :now)
                on conflict (user_id, idempotency_key) do nothing
                """)
                .param("userId", userId).param("key", key).param("hash", requestHash).param("now", Timestamp.from(now))
                .update() == 1;
    }

    @Override
    public Optional<Entry> find(UUID userId, String key) {
        return jdbc.sql("""
                select request_hash, response_status, response_body, created_at from idempotency_key
                where user_id = :userId and idempotency_key = :key
                """)
                .param("userId", userId).param("key", key)
                .query((rs, n) -> new Entry(rs.getString(1), (Integer) rs.getObject(2), rs.getString(3),
                        rs.getTimestamp(4).toInstant()))
                .optional();
    }

    @Override
    public void complete(UUID userId, String key, int status, String body) {
        jdbc.sql("""
                update idempotency_key set response_status = :status, response_body = :body
                where user_id = :userId and idempotency_key = :key
                """)
                .param("userId", userId).param("key", key).param("status", status).param("body", body)
                .update();
    }

    @Override
    public void release(UUID userId, String key) {
        jdbc.sql("delete from idempotency_key where user_id = :userId and idempotency_key = :key")
                .param("userId", userId).param("key", key).update();
    }

    @Override
    public int purgeOlderThan(Instant before) {
        return jdbc.sql("delete from idempotency_key where created_at < :before")
                .param("before", Timestamp.from(before)).update();
    }

    @Override
    public void deleteByUserId(UUID userId) {
        jdbc.sql("delete from idempotency_key where user_id = :userId").param("userId", userId).update();
    }
}
