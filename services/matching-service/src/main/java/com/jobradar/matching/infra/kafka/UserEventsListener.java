package com.jobradar.matching.infra.kafka;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.matching.application.UserErasure;
import com.jobradar.starter.events.EventEnvelopeReader;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** {@code jobradar.user.v1}: matching only cares about deletions (registration has no profile yet). */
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

    @KafkaListener(topics = Topics.USER, autoStartup = "${jobradar.matching.listeners.auto-startup:true}")
    void onMessage(ConsumerRecord<String, String> record) {
        // The raw record, not a String payload: Modulith's JSON message converter would otherwise try to
        // convert the envelope before we see it.
        reader.read(record.value()).ifPresent(envelope -> handler.runOnce(envelope.eventId(), () -> {
            if (envelope.data() instanceof UserDeleted e) {
                erasure.erase(e.userId());
            }
        }));
    }
}
