package com.jobradar.application.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * CV versions announced by {@code cv.tailored}. tailoring-service serves any PDF to a service token,
 * so this is what stops a user from attaching a CV version id that is not theirs.
 */
public interface CvVersionRegistry {

    void record(UUID cvVersionId, UUID userId, UUID postingId, double atsScore, Instant now);

    boolean belongsTo(UUID cvVersionId, UUID userId);

    Optional<UUID> latestFor(UUID userId, UUID postingId);

    void deleteByUserId(UUID userId);
}
