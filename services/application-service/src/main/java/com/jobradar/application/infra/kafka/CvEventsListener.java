package com.jobradar.application.infra.kafka;

import com.jobradar.application.application.ProposalService;
import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code cv.tailored} from tailoring-service puts the posting in the user's review queue. The listener
 * only parses and dispatches; idempotency and the transaction live in {@link ProposalService}.
 */
@Component
public class CvEventsListener {

    private static final Logger log = LoggerFactory.getLogger(CvEventsListener.class);

    private final EventEnvelopeReader reader;
    private final ProposalService proposals;

    public CvEventsListener(EventEnvelopeReader reader, ProposalService proposals) {
        this.reader = reader;
        this.proposals = proposals;
    }

    @KafkaListener(topics = Topics.CV, autoStartup = "${jobradar.applications.listeners.auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        // The raw record, not a String payload: Modulith's JSON converter would otherwise try to convert it first.
        Optional<EventEnvelope<DomainEvent>> envelope = reader.read(record.value());
        if (envelope.isEmpty()) {
            return;
        }
        if (envelope.get().data() instanceof CvTailored tailored) {
            proposals.onCvTailored(envelope.get().eventId(), tailored);
        } else {
            log.debug("Ignoring {} on {}", envelope.get().type(), Topics.CV);
        }
    }
}
