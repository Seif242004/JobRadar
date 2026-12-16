package com.jobradar.ingestion.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Remembers the first answer to a manual-posting request per user and {@code Idempotency-Key}. */
public interface IdempotencyStore {

    /** The stored answer when the key was used at or after {@code since}. */
    Optional<StoredResponse> find(UUID userId, String key, Instant since);

    /**
     * Stores the answer, replacing one stored before {@code replaceBefore} (outside the replay window).
     *
     * @throws org.springframework.dao.DuplicateKeyException when the key holds a newer answer, that
     *         is, a concurrent request with the same key got there first
     */
    void save(UUID userId, String key, StoredResponse response, Instant at, Instant replaceBefore);

    /**
     * @param requestHash hash of the request body, so a key reused for a different request is rejected
     * @param postingId   the posting the request resolved to
     * @param status      the HTTP status first returned (201 created, 200 already known)
     */
    record StoredResponse(String requestHash, UUID postingId, int status) {}
}
