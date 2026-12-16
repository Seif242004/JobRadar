package com.jobradar.notification.application.port;

import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A local read model of the user's applications, built from application.* events, so the digest can
 * count pending approvals and due follow-ups without calling application-service.
 */
public interface ApplicationViewStore {

    record TrackedApplication(UUID applicationId, UUID userId, UUID postingId, ApplicationStatus status,
            Instant sentAt) {}

    void upsertStatus(UUID applicationId, UUID userId, UUID postingId, ApplicationStatus status, Instant now);

    void markSent(UUID applicationId, UUID userId, UUID postingId, Instant sentAt, Instant now);

    int countByStatus(UUID userId, ApplicationStatus status);

    /** Waiting applications sent at or before {@code sentBefore} whose reminder has not gone out. */
    List<TrackedApplication> findFollowUpsDue(UUID userId, Instant sentBefore);

    void markFollowUpNotified(UUID applicationId, Instant now);
}
