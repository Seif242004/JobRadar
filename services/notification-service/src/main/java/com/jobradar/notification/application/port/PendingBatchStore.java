package com.jobradar.notification.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Warm matches waiting for the next three-hourly batch. */
public interface PendingBatchStore {

    record PendingItem(UUID postingId, Double fitScore) {}

    /** Idempotent: a posting is queued at most once per user. */
    void enqueue(UUID userId, UUID postingId, Double fitScore, Instant now);

    List<UUID> usersWithPending();

    /**
     * Marks the user's queued postings as batched and returns them, best fit first. Postings that
     * were pushed on their own in the meantime (they turned hot) are marked but not returned.
     */
    List<PendingItem> claim(UUID userId, Instant now);
}
