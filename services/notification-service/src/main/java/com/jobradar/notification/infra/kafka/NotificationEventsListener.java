package com.jobradar.notification.infra.kafka;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.InterviewSoon;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.SavedJobClosing;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.notification.application.ApplicationActivityService;
import com.jobradar.notification.application.MatchAlertService;
import com.jobradar.notification.application.UserLifecycleService;
import com.jobradar.starter.events.EventEnvelopeReader;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * The service's only inputs from other services. Each listener parses the envelope and dispatches on
 * the payload type; idempotency and the transaction live in the application services, so a redelivered
 * event is a no-op and a failure rolls back both the change and the processed-event marker (the error
 * handler then retries and finally dead-letters the record).
 */
@Component
public class NotificationEventsListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventsListener.class);

    private final EventEnvelopeReader reader;
    private final UserLifecycleService users;
    private final MatchAlertService matches;
    private final ApplicationActivityService applications;

    public NotificationEventsListener(EventEnvelopeReader reader, UserLifecycleService users, MatchAlertService matches,
            ApplicationActivityService applications) {
        this.reader = reader;
        this.users = users;
        this.matches = matches;
        this.applications = applications;
    }

    @KafkaListener(id = "notification-users", topics = Topics.USER)
    public void onUserEvent(ConsumerRecord<String, String> record) {
        reader.read(record.value()).ifPresent(this::dispatch);
    }

    @KafkaListener(id = "notification-matches", topics = {Topics.MATCH, Topics.CV})
    public void onMatchEvent(ConsumerRecord<String, String> record) {
        reader.read(record.value()).ifPresent(this::dispatch);
    }

    @KafkaListener(id = "notification-applications", topics = Topics.APPLICATION)
    public void onApplicationEvent(ConsumerRecord<String, String> record) {
        reader.read(record.value()).ifPresent(this::dispatch);
    }

    /** Package-private so the dispatch table is unit-testable without a broker. */
    void dispatch(EventEnvelope<DomainEvent> event) {
        switch (event.data()) {
            case UserRegistered e -> users.onRegistered(event.eventId(), e);
            case UserDeleted e -> users.onDeleted(event.eventId(), e);
            case MatchScored e -> matches.onMatchScored(event.eventId(), event.occurredAt(), e);
            case SavedJobClosing e -> matches.onSavedClosing(event.eventId(), e);
            case CvTailored e -> matches.onCvTailored(event.eventId(), e);
            case ApplicationProposed e -> applications.onProposed(event.eventId(), e);
            case ApplicationApproved e -> applications.onApproved(event.eventId(), e);
            case ApplicationSent e -> applications.onSent(event.eventId(), e);
            case InterviewSoon e -> applications.onInterviewSoon(event.eventId(), e);
            case ApplicationStatusChanged e -> applications.onStatusChanged(event.eventId(), event.occurredAt(), e);
            default -> log.debug("Ignoring {} {}", event.type(), event.eventId());
        }
    }
}
