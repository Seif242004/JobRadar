package com.jobradar.profile.infra.kafka;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.profile.application.ProfileProvisioningService;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reacts to account lifecycle events from identity-service. The listener only parses and dispatches;
 * idempotency and the transaction live in the application service, so a redelivered event is a no-op
 * and a failure rolls back both the profile change and the processed-event marker.
 */
@Component
public class UserEventsListener {

    private static final Logger log = LoggerFactory.getLogger(UserEventsListener.class);

    private final EventEnvelopeReader reader;
    private final ProfileProvisioningService provisioning;

    public UserEventsListener(EventEnvelopeReader reader, ProfileProvisioningService provisioning) {
        this.reader = reader;
        this.provisioning = provisioning;
    }

    @KafkaListener(topics = Topics.USER)
    public void onMessage(ConsumerRecord<String, String> record) {
        // The raw record, not a String payload: Modulith's JSON message converter would otherwise try to
        // convert the JSON envelope into the String parameter and fail before this method runs.
        Optional<EventEnvelope<DomainEvent>> envelope = reader.read(record.value());
        if (envelope.isEmpty()) {
            // A type this version does not know (a newer producer): skip rather than block the partition.
            return;
        }
        EventEnvelope<DomainEvent> event = envelope.get();
        switch (event.data()) {
            case UserRegistered registered -> provisioning.onUserRegistered(event.eventId(), registered);
            case UserDeleted deleted -> provisioning.onUserDeleted(event.eventId(), deleted);
            default -> log.debug("Ignoring {} on {}", event.type(), Topics.USER);
        }
    }
}
