package com.jobradar.application.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** First responses stored per (user, Idempotency-Key). */
public interface IdempotencyStore {

    /** A stored record; {@code status == null} while the first request is still running. */
    record Entry(String requestHash, Integer status, String body, Instant createdAt) {}

    /** Inserts a placeholder; false when the key already exists (then read it with {@link #find}). */
    boolean begin(UUID userId, String key, String requestHash, Instant now);

    Optional<Entry> find(UUID userId, String key);

    void complete(UUID userId, String key, int status, String body);

    /** Forgets a key whose first request failed before producing a response, so the client can retry. */
    void release(UUID userId, String key);

    int purgeOlderThan(Instant before);

    void deleteByUserId(UUID userId);
}
