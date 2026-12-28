package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.OAuthStateRepository;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.domain.Application;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Housekeeping the scheduler runs: due follow-ups, interviews a day away, stuck sends, ledger repair, expired keys and states. */
@Service
public class MaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceService.class);

    private final FollowUpService followUps;
    private final InterviewReminder interviews;
    private final SendLedger ledger;
    private final ApplicationRepository applications;
    private final ApprovalSteps steps;
    private final IdempotencyService idempotency;
    private final OAuthStateRepository states;
    private final ApplicationSettings settings;
    private final Clock clock;

    public MaintenanceService(FollowUpService followUps, InterviewReminder interviews, SendLedger ledger,
            ApplicationRepository applications, ApprovalSteps steps, IdempotencyService idempotency, OAuthStateRepository states,
            ApplicationSettings settings, Clock clock) {
        this.followUps = followUps;
        this.interviews = interviews;
        this.ledger = ledger;
        this.applications = applications;
        this.steps = steps;
        this.idempotency = idempotency;
        this.states = states;
        this.settings = settings;
        this.clock = clock;
    }

    public void run() {
        int due = followUps.markDue();
        int announced = interviews.announceDue();
        Instant now = clock.instant();
        // A send that never finished (the process died mid-call) may have reached Gmail: never retry it.
        int stuck = ledger.expireInFlight(now.minus(settings.sendStuckAfter()), now);
        int repaired = 0;
        for (Application application : applications.findApprovedWithSentLedger(100)) {
            steps.completeSent(application.userId(), application.id(), null);
            repaired++;
        }
        int keys = idempotency.purgeExpired();
        int expiredStates = purgeStates(now);
        if (due + announced + stuck + repaired + keys + expiredStates > 0) {
            log.info("Maintenance: {} follow-ups due, {} interviews announced, {} stuck sends marked uncertain, {} statuses repaired, "
                    + "{} idempotency keys and {} OAuth states purged", due, announced, stuck, repaired, keys, expiredStates);
        }
    }

    private int purgeStates(Instant now) {
        return states.deleteExpired(now);
    }
}
