package com.jobradar.application.application.port;

import com.jobradar.application.domain.Application;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Applications are always looked up together with their owner, so one user can never reach another's. */
public interface ApplicationRepository {

    Optional<Application> findByIdAndUserId(UUID id, UUID userId);

    Optional<Application> findByUserIdAndPostingId(UUID userId, UUID postingId);

    /** Newest first (UUIDv7 ids sort by creation), strictly older than {@code beforeId} when given. */
    List<Application> page(UUID userId, ApplicationStatus status, UUID beforeId, int limit);

    List<Application> findAllByUserId(UUID userId);

    /** Approvals that send email since {@code since}: what the daily cap counts. */
    long countEmailApprovalsSince(UUID userId, Instant since);

    /** APPROVED applications whose ledger says the email went out: left over by a crash between the two writes. */
    List<Application> findApprovedWithSentLedger(int limit);

    /** Planned interviews between the two times that the user has not been reminded of, soonest first. */
    List<Application> findInterviewsToRemind(Instant from, Instant to, int limit);

    Application save(Application application);

    void deleteByUserId(UUID userId);
}
