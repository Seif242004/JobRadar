package com.jobradar.agent.infra.kafka;

import com.jobradar.agent.application.UserDataEraser;
import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * The agent consumes one event: {@code user.deleted}, to erase the user's conversations. Everything
 * else on the user topic (registrations) is ignored.
 */
@Component
public class UserEventsListener {

    private static final Logger log = LoggerFactory.getLogger(UserEventsListener.class);

    private final EventEnvelopeReader reader;
    private final UserDataEraser eraser;

    public UserEventsListener(EventEnvelopeReader reader, UserDataEraser eraser) {
        this.reader = reader;
        this.eraser = eraser;
    }

    @KafkaListener(topics = Topics.USER)
    public void onMessage(ConsumerRecord<String, String> record) {
        Optional<EventEnvelope<DomainEvent>> envelope = reader.read(record.value());
        if (envelope.isEmpty()) {
            return;
        }
        EventEnvelope<DomainEvent> event = envelope.get();
        if (event.data() instanceof UserDeleted deleted) {
            eraser.onUserDeleted(event.eventId(), deleted.userId());
        } else {
            log.debug("Ignoring {} on {}", event.type(), Topics.USER);
        }
    }
}
