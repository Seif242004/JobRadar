package com.jobradar.tailoring.infra.kafka;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.starter.events.EventEnvelopeReader;
import com.jobradar.tailoring.application.AutoTailoring;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** {@code jobradar.match.v1}: a strong match gets a CV without the user asking. */
@Component
class MatchEventsListener {

    private final EventEnvelopeReader reader;
    private final IdempotentHandler handler;
    private final AutoTailoring autoTailoring;

    MatchEventsListener(EventEnvelopeReader reader, IdempotentHandler handler, AutoTailoring autoTailoring) {
        this.reader = reader;
        this.handler = handler;
        this.autoTailoring = autoTailoring;
    }

    @KafkaListener(topics = Topics.MATCH, autoStartup = "${jobradar.tailoring.listeners.auto-startup:true}")
    void onMessage(ConsumerRecord<String, String> record) {
        // The raw record, not a String payload: Modulith's JSON message converter would otherwise try to
        // convert the envelope before we see it.
        reader.read(record.value()).ifPresent(envelope -> handler.runOnce(envelope.eventId(), () -> {
            if (envelope.data() instanceof MatchScored e) {
                autoTailoring.onMatchScored(e);
            }
        }));
    }
}
