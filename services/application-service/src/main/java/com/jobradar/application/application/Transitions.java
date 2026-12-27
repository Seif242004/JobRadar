package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.FollowUpRepository;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.ApplicationStateMachine;
import com.jobradar.application.domain.FollowUp;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single place a status changes. Every transition stores the application, appends its history row,
 * publishes the events through the outbox and keeps follow-ups in step, all in the caller's
 * transaction, so none of these can exist without the others.
 */
@Component
public class Transitions {

    private final ApplicationRepository applications;
    private final HistoryRepository history;
    private final FollowUpRepository followUps;
    private final ApplicationEvents events;
    private final ApplicationSettings settings;
    private final Clock clock;

    public Transitions(ApplicationRepository applications, HistoryRepository history, FollowUpRepository followUps,
            ApplicationEvents events, ApplicationSettings settings, Clock clock) {
        this.applications = applications;
        this.history = history;
        this.followUps = followUps;
        this.events = events;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void move(Application application, ApplicationStatus to, Actor actor, String note) {
        ApplicationStatus from = application.status();
        record(application, from, application.transitionTo(to, actor, note, clock.instant()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void markSent(Application application, String messageId) {
        ApplicationStatus from = application.status();
        record(application, from, application.markSent(messageId, clock.instant()));
    }

    /** The open reminder follows the day the application went out. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void moveFollowUp(Application application) {
        Instant now = clock.instant();
        followUps.findByApplicationIdAndStatusIn(application.id(), EnumSet.of(FollowUpStatus.SCHEDULED, FollowUpStatus.DUE))
                .forEach(f -> {
                    f.reschedule(application.sentAt().plus(settings.followUpAfter()), now);
                    f.markDue(now);
                    followUps.save(f);
                });
    }

    /**
     * Takes back the last change: its history row goes, so the statistics never count it, and a follow-up it
     * had cancelled is on again.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void undo(Application application, HistoryEntry last, HistoryEntry before) {
        ApplicationStatus from = application.status();
        application.undo(last, before);
        applications.save(application);
        history.delete(last);
        Instant now = clock.instant();
        if (ApplicationStateMachine.awaitingReply(from)) {
            followUps.cancelOpen(application.id(), now);
        } else if (ApplicationStateMachine.awaitingReply(application.status())) {
            followUps.findByApplicationIdAndStatusIn(application.id(), EnumSet.of(FollowUpStatus.CANCELLED)).stream()
                    .max(Comparator.comparing(FollowUp::createdAt))
                    .ifPresent(f -> {
                        f.reopen(now);
                        followUps.save(f);
                    });
        }
        events.undone(application, from);
    }

    private void record(Application application, ApplicationStatus from, HistoryEntry entry) {
        applications.save(application);
        history.save(entry);
        ApplicationStatus to = application.status();
        if (ApplicationStateMachine.awaitingReply(to) && !ApplicationStateMachine.awaitingReply(from)) {
            followUps.save(FollowUp.after(application, settings.followUpAfter(), clock.instant()));
        } else if (ApplicationStateMachine.awaitingReply(from) && !ApplicationStateMachine.awaitingReply(to)) {
            // An answer (or a withdrawal) makes the reminder moot.
            followUps.cancelOpen(application.id(), clock.instant());
        }
        events.transitioned(application, from);
    }
}
