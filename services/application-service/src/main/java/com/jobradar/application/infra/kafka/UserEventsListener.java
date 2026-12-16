package com.jobradar.application.infra.kafka;

import com.jobradar.application.application.ErasureService;
import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** {@code user.deleted}: erase everything of the user (registration needs nothing here). */
@Component
public class UserEventsListener {

    private final EventEnvelopeReader reader;
    private final ErasureService erasure;

    public UserEventsListener(EventEnvelopeReader reader, ErasureService erasure) {
        this.reader = reader;
        this.erasure = erasure;
    }

    @KafkaListener(topics = Topics.USER, autoStartup = "${jobradar.applications.listeners.auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        Optional<EventEnvelope<DomainEvent>> envelope = reader.read(record.value());
        if (envelope.isPresent() && envelope.get().data() instanceof UserDeleted deleted) {
            erasure.onUserDeleted(envelope.get().eventId(), deleted);
        }
    }
}
