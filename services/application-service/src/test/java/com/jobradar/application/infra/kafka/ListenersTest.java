package com.jobradar.application.infra.kafka;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.jobradar.application.application.ErasureService;
import com.jobradar.application.application.ProposalService;
import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Feeds the listeners real wire JSON, as it arrives from Kafka, and checks the dispatch. */
class ListenersTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final EventEnvelopeReader reader = new EventEnvelopeReader(json);
    private final ProposalService proposals = mock(ProposalService.class);
    private final ErasureService erasure = mock(ErasureService.class);
    private final CvEventsListener cvListener = new CvEventsListener(reader, proposals);
    private final UserEventsListener userListener = new UserEventsListener(reader, erasure);
    private final UUID userId = UUID.randomUUID();

    @Test
    void aTailoredCvIsProposed() {
        CvTailored event = new CvTailored(userId, UUID.randomUUID(), UUID.randomUUID(), 0.82, "cv/key.pdf");
        EventEnvelope<CvTailored> envelope = EventEnvelope.of(event, "tailoring-service");

        cvListener.onMessage(record(Topics.CV, json.writeValueAsString(envelope)));

        verify(proposals).onCvTailored(envelope.eventId(), event);
    }

    @Test
    void aDeletedUserIsErased() {
        EventEnvelope<UserDeleted> envelope = EventEnvelope.of(new UserDeleted(userId), "identity-service");

        userListener.onMessage(record(Topics.USER, json.writeValueAsString(envelope)));

        verify(erasure).onUserDeleted(envelope.eventId(), new UserDeleted(userId));
    }

    @Test
    void unknownTypesAndOtherEventsAreSkipped() {
        String unknown = """
                {"eventId":"%s","type":"cv.renamed","version":1,"occurredAt":"2026-12-16T10:00:00Z",
                 "source":"tailoring-service","data":{"userId":"%s"}}
                """.formatted(UUID.randomUUID(), userId);
        cvListener.onMessage(record(Topics.CV, unknown));
        EventEnvelope<DomainEvent> other = EventEnvelope.of(new UserDeleted(userId), "identity-service");
        cvListener.onMessage(record(Topics.CV, json.writeValueAsString(other)));

        verifyNoInteractions(proposals);
    }

    @Test
    void newFieldsFromNewerProducersDoNotBreakConsumption() {
        UUID eventId = UUID.randomUUID();
        UUID postingId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        cvListener.onMessage(record(Topics.CV, """
                {"eventId":"%s","type":"cv.tailored","version":1,"occurredAt":"2026-12-16T10:00:00Z",
                 "source":"tailoring-service","extra":1,
                 "data":{"userId":"%s","postingId":"%s","cvVersionId":"%s","atsScore":0.9,"pdfKey":"k","model":"x"}}
                """.formatted(eventId, userId, postingId, cvId)));

        verify(proposals).onCvTailored(eventId, new CvTailored(userId, postingId, cvId, 0.9, "k"));
    }

    private ConsumerRecord<String, String> record(String topic, String value) {
        return new ConsumerRecord<>(topic, 0, 0L, userId.toString(), value);
    }
}
