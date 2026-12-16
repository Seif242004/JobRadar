package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.UserLocks;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.DailyCap;
import com.jobradar.application.domain.IllegalTransitionException;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The transactional steps of approving and sending, one short transaction each. The email itself is
 * sent between them, outside any transaction, so a slow Gmail call never holds a database lock and a
 * rollback can never "unsend" an email.
 */
@Component
public class ApprovalSteps {

    /** What {@link #approve} did. */
    public enum Step { APPROVED, UNCHANGED }

    private final ApplicationRepository applications;
    private final UserLocks locks;
    private final Transitions transitions;
    private final Clock clock;

    public ApprovalSteps(ApplicationRepository applications, UserLocks locks, Transitions transitions, Clock clock) {
        this.applications = applications;
        this.locks = locks;
        this.transitions = transitions;
        this.clock = clock;
    }

    /**
     * PROPOSED → APPROVED. For an application that sends email the daily cap is checked under a per-user
     * lock, so two concurrent approvals cannot both take the last slot.
     *
     * @param cap the user's cap; required for EMAIL applications, ignored otherwise
     * @throws DailyCapReachedException when the cap is used up (the application stays PROPOSED)
     */
    @Transactional
    public Step approve(UUID userId, UUID applicationId, DailyCap cap) {
        locks.lockApprovals(userId);
        Application application = applications.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> Problems.applicationNotFound(applicationId));
        if (application.status() != ApplicationStatus.PROPOSED) {
            if (application.status() == ApplicationStatus.WITHDRAWN) {
                throw Problems.illegalTransition(
                        new IllegalTransitionException(application.status(), ApplicationStatus.APPROVED));
            }
            // Approving twice is not an error: approval is idempotent and never sends twice.
            return Step.UNCHANGED;
        }
        if (application.isEmail()) {
            Instant now = clock.instant();
            long used = applications.countEmailApprovalsSince(userId, cap.dayStart(now));
            if (!cap.allowsAnother(used)) {
                throw new DailyCapReachedException(cap.limit(), used, cap.nextReset(now));
            }
        }
        transitions.move(application, ApplicationStatus.APPROVED, Actor.USER, null);
        return Step.APPROVED;
    }

    /** APPROVED → SENT, after the send ledger already recorded that the email left. */
    @Transactional
    public void completeSent(UUID userId, UUID applicationId, String messageId) {
        Application application = applications.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> Problems.applicationNotFound(applicationId));
        if (application.status() == ApplicationStatus.APPROVED) {
            transitions.markSent(application, messageId);
        }
    }

    @Transactional
    public void recordFailure(UUID userId, UUID applicationId, String reason) {
        applications.findByIdAndUserId(applicationId, userId).ifPresent(application -> {
            application.recordSendFailure(reason, clock.instant());
            applications.save(application);
        });
    }
}
