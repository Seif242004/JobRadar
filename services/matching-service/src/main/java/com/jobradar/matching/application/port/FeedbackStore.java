package com.jobradar.matching.application.port;

import com.jobradar.contracts.events.FeedbackKind;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** {@code feedback}: what the user did with a posting, with the feature vector they were shown. */
public interface FeedbackStore {

    void save(Entry entry);

    void deleteUser(UUID userId);

    record Entry(UUID id, UUID userId, UUID postingId, FeedbackKind kind, Double fitScore,
            Map<String, Object> features, Instant createdAt) {}
}
