package com.jobradar.application.application;

import com.jobradar.application.application.port.FollowUpRepository;
import com.jobradar.application.application.view.FollowUpView;
import com.jobradar.application.domain.FollowUp;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Follow-up reminders: the scheduler marks them due, the user closes them. */
@Service
public class FollowUpService {

    private final FollowUpRepository followUps;
    private final Clock clock;

    public FollowUpService(FollowUpRepository followUps, Clock clock) {
        this.followUps = followUps;
        this.clock = clock;
    }

    @Transactional
    public int markDue() {
        return followUps.markDue(clock.instant());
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
            followUp.complete(clock.instant());
            followUps.save(followUp);
        }
        return FollowUpView.of(followUp);
    }
}
