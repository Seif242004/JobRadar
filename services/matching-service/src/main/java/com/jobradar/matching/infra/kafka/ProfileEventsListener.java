package com.jobradar.matching.infra.kafka;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.matching.application.ProfileSync;
import com.jobradar.starter.events.EventEnvelopeReader;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** {@code jobradar.profile.v1}: preferences or bullets changed. */
@Component
class ProfileEventsListener {

    private final EventEnvelopeReader reader;
    private final IdempotentHandler handler;
    private final ProfileSync sync;

    ProfileEventsListener(EventEnvelopeReader reader, IdempotentHandler handler, ProfileSync sync) {
        this.reader = reader;
        this.handler = handler;
        this.sync = sync;
    }

    @KafkaListener(topics = Topics.PROFILE, autoStartup = "${jobradar.matching.listeners.auto-startup:true}")
    void onMessage(ConsumerRecord<String, String> record) {
        // The raw record, not a String payload: Modulith's JSON message converter would otherwise try to
        // convert the envelope before we see it.
        reader.read(record.value()).ifPresent(envelope -> handler.runOnce(envelope.eventId(), () -> {
            if (envelope.data() instanceof ProfileChanged e) {
                sync.onProfileChanged(e.userId(), e.changed());
            }
        }));
    }
}
