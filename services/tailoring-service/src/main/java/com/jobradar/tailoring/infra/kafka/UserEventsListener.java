package com.jobradar.tailoring.infra.kafka;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.starter.events.EventEnvelopeReader;
import com.jobradar.tailoring.application.UserErasure;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** {@code jobradar.user.v1}: tailoring only cares about deletions. */
@Component
class UserEventsListener {

    private final EventEnvelopeReader reader;
    private final IdempotentHandler handler;
    private final UserErasure erasure;

    UserEventsListener(EventEnvelopeReader reader, IdempotentHandler handler, UserErasure erasure) {
        this.reader = reader;
        this.handler = handler;
        this.erasure = erasure;
    }

    @KafkaListener(topics = Topics.USER, autoStartup = "${jobradar.tailoring.listeners.auto-startup:true}")
    void onMessage(ConsumerRecord<String, String> record) {
        reader.read(record.value()).ifPresent(envelope -> handler.runOnce(envelope.eventId(), () -> {
            if (envelope.data() instanceof UserDeleted e) {
                erasure.erase(e.userId());
            }
        }));
    }
}
