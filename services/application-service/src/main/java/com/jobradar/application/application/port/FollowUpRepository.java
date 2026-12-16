package com.jobradar.application.application.port;

import com.jobradar.application.domain.FollowUp;
import com.jobradar.application.domain.FollowUpStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FollowUpRepository {

    FollowUp save(FollowUp followUp);

    Optional<FollowUp> findByIdAndUserId(UUID id, UUID userId);

    List<FollowUp> findByApplicationIdAndStatusIn(UUID applicationId, Collection<FollowUpStatus> statuses);

    List<FollowUp> findByUserIdAndStatusOrderByDueAtAsc(UUID userId, FollowUpStatus status);

    /** SCHEDULED → DUE for every follow-up whose time has come; returns how many changed. */
    int markDue(Instant now);

    /** Closes the open follow-ups of an application that no longer waits for an answer. */
    int cancelOpen(UUID applicationId, Instant now);

    void deleteByUserId(UUID userId);
}
