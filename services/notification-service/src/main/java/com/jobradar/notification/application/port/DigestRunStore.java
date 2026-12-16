package com.jobradar.notification.application.port;

import com.jobradar.notification.domain.DigestSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface DigestRunStore {

    record DigestRun(LocalDate day, Instant ranAt) {}

    Optional<DigestRun> lastRun(UUID userId);

    /** Records the run for the day; false when another run (or instance) already did. */
    boolean tryStart(UUID userId, LocalDate day, Instant now);

    void finish(UUID userId, LocalDate day, DigestSummary summary, UUID notificationId);
}
