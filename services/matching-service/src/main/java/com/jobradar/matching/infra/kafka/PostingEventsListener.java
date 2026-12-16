package com.jobradar.matching.infra.kafka;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.PostingUpdated;
import com.jobradar.matching.application.PostingIndexer;
import com.jobradar.starter.events.EventEnvelopeReader;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** {@code jobradar.posting.v1}: new, changed and closed postings. */
@Component
class PostingEventsListener {

    private final EventEnvelopeReader reader;
    private final IdempotentHandler handler;
    private final PostingIndexer indexer;

    PostingEventsListener(EventEnvelopeReader reader, IdempotentHandler handler, PostingIndexer indexer) {
        this.reader = reader;
        this.handler = handler;
        this.indexer = indexer;
    }

    @KafkaListener(topics = Topics.POSTING, autoStartup = "${jobradar.matching.listeners.auto-startup:true}")
    void onMessage(ConsumerRecord<String, String> record) {
        // The raw record, not a String payload: Modulith's JSON message converter would otherwise try to
        // convert the envelope before we see it.
        reader.read(record.value()).ifPresent(envelope -> handler.runOnce(envelope.eventId(), () -> {
            switch (envelope.data()) {
                case PostingIngested e -> indexer.onIngested(e);
                case PostingUpdated e -> indexer.onUpdated(e.postingId());
                case PostingClosed e -> indexer.onClosed(e.postingId(), envelope.occurredAt());
                default -> { /* another type on this topic: not ours */ }
            }
        }));
    }
}
