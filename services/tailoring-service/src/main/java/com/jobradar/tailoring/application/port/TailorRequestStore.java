package com.jobradar.tailoring.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Remembers which CV version answered a {@code POST /cv-versions} per user and {@code Idempotency-Key}. */
public interface TailorRequestStore {

    Optional<Stored> find(UUID userId, String key, Instant since);

    /**
     * Stores the answer, replacing one stored before {@code replaceBefore} (outside the replay window).
     *
     * @return false when the key already holds a newer answer: a concurrent request got there first
     */
    boolean save(UUID userId, String key, Stored stored, Instant at, Instant replaceBefore);

    int deleteByUser(UUID userId);

    /** @param requestHash hash of the request body, so a key reused for another request is rejected */
    record Stored(String requestHash, UUID cvVersionId) {}
}
