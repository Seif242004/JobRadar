package com.jobradar.ingestion.infra.jdbc;

import static com.jobradar.ingestion.infra.jdbc.Sql.ts;

import com.jobradar.ingestion.application.port.IdempotencyStore;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIdempotencyStore implements IdempotencyStore {

    private final JdbcClient jdbc;

    JdbcIdempotencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<StoredResponse> find(UUID userId, String key, Instant since) {
        return jdbc.sql("""
                select request_hash, posting_id, response_status from manual_posting_request
                where user_id = :user and idempotency_key = :key and created_at >= :since
                """)
                .param("user", userId)
                .param("key", key)
                .param("since", ts(since))
                .query((rs, n) -> new StoredResponse(rs.getString("request_hash"), rs.getObject("posting_id", UUID.class),
                        rs.getInt("response_status")))
                .optional();
    }

    @Override
    public void save(UUID userId, String key, StoredResponse response, Instant at, Instant replaceBefore) {
        int rows = jdbc.sql("""
                insert into manual_posting_request (user_id, idempotency_key, request_hash, posting_id, response_status,
                    created_at)
                values (:user, :key, :hash, :posting, :status, :at)
                on conflict (user_id, idempotency_key) do update set request_hash = excluded.request_hash,
                    posting_id = excluded.posting_id, response_status = excluded.response_status,
                    created_at = excluded.created_at
                where manual_posting_request.created_at < :replaceBefore
                """)
                .param("user", userId)
                .param("key", key)
                .param("hash", response.requestHash())
                .param("posting", response.postingId())
                .param("status", response.status())
                .param("at", ts(at))
                .param("replaceBefore", ts(replaceBefore))
                .update();
        if (rows == 0) {
            throw new DuplicateKeyException("Idempotency-Key " + key + " was stored by a concurrent request");
        }
    }
}
