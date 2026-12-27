package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.FollowUpRepository;
import com.jobradar.application.application.view.FollowUpView;
import com.jobradar.application.domain.ApplicationStateMachine;
import com.jobradar.application.domain.FollowUp;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Follow-up reminders: the scheduler marks them due, the user closes them. */
@Service
public class FollowUpService {

    /** A reminder a week for a month and a half; then the user has heard it often enough. */
    static final int MAX_ROUNDS = 5;

    private final FollowUpRepository followUps;
    private final ApplicationRepository applications;
    private final ApplicationSettings settings;
    private final Clock clock;

    public FollowUpService(FollowUpRepository followUps, ApplicationRepository applications,
            ApplicationSettings settings, Clock clock) {
        this.followUps = followUps;
        this.applications = applications;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional
    public int markDue() {
        return followUps.markDue(clock.instant());
    }

    /**
     * Someone who followed up is still waiting: without another date the application was never brought up
     * again, not even to call it unanswered. After a few rounds it is left alone.
     */
    private void remindAgain(FollowUp done, Instant now) {
        int rounds = followUps.findByApplicationIdAndStatusIn(done.applicationId(), EnumSet.of(FollowUpStatus.DONE)).size();
        if (rounds >= MAX_ROUNDS) {
            return;
        }
        applications.findByIdAndUserId(done.applicationId(), done.userId())
                .filter(a -> ApplicationStateMachine.awaitingReply(a.status()))
                .ifPresent(a -> followUps.save(FollowUp.next(a, now.plus(settings.followUpAfter()), now)));
    }

    /** Puts a due reminder off for some days. */
    @Transactional
    public FollowUpView snooze(UUID userId, UUID followUpId, int days) {
        FollowUp followUp = followUps.findByIdAndUserId(followUpId, userId)
                .orElseThrow(() -> ApiException.notFound("Follow-up", followUpId));
        if (followUp.isOpen()) {
            Instant now = clock.instant();
            followUp.snooze(now.plus(Duration.ofDays(days)), now);
            followUps.save(followUp);
        }
        return FollowUpView.of(followUp);
    }

    @Transactional
    public FollowUpView complete(UUID userId, UUID followUpId) {
        FollowUp followUp = followUps.findByIdAndUserId(followUpId, userId)
                .orElseThrow(() -> ApiException.notFound("Follow-up", followUpId));
        if (followUp.isOpen()) {
            Instant now = clock.instant();
            followUp.complete(now);
            followUps.save(followUp);
            remindAgain(followUp, now);
        }
        return FollowUpView.of(followUp);
    }
}
