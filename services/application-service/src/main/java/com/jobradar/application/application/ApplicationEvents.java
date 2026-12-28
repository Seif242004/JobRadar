package com.jobradar.application.application;

import com.jobradar.application.domain.Application;
import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.InterviewSoon;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Publishes the contract events. Called inside the use case's transaction, so Spring Modulith writes
 * them to the outbox atomically with the state change and Kafka sees them only after commit.
 */
@Component
public class ApplicationEvents {

    private final ApplicationEventPublisher publisher;

    public ApplicationEvents(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    public void proposed(Application a) {
        publisher.publishEvent(new ApplicationProposed(a.userId(), a.id(), a.postingId(), a.channel()));
    }

    /** A step taken back: only the change itself, never the milestone again. */
    public void undone(Application a, ApplicationStatus from) {
        publisher.publishEvent(new ApplicationStatusChanged(a.userId(), a.id(), a.postingId(), from, a.status()));
    }

    public void interviewSoon(Application a) {
        publisher.publishEvent(new InterviewSoon(a.userId(), a.id(), a.postingId(), a.interviewAt()));
    }

    /** One transition: always {@code status-changed}, plus the milestone event when there is one. */
    public void transitioned(Application a, ApplicationStatus from) {
        if (a.status() == ApplicationStatus.APPROVED) {
            publisher.publishEvent(new ApplicationApproved(a.userId(), a.id(), a.postingId()));
        }
        if (a.status() == ApplicationStatus.SENT || a.status() == ApplicationStatus.APPLIED_MANUALLY) {
            // The contract: "an approved application left the system (email sent, or the user applied on the site)".
            publisher.publishEvent(new ApplicationSent(a.userId(), a.id(), a.postingId(), a.sentAt()));
        }
        publisher.publishEvent(new ApplicationStatusChanged(a.userId(), a.id(), a.postingId(), from, a.status()));
    }
}
