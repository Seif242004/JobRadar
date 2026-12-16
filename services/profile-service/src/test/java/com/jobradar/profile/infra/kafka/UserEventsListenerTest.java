package com.jobradar.profile.infra.kafka;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.profile.application.ProfileProvisioningService;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Feeds the listener real wire JSON, as it arrives from Kafka, and checks the dispatch. */
class UserEventsListenerTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final ProfileProvisioningService provisioning = mock(ProfileProvisioningService.class);
    private final UserEventsListener listener = new UserEventsListener(new EventEnvelopeReader(json), provisioning);
    private final UUID userId = UUID.randomUUID();

    private void deliver(String value) {
        listener.onMessage(new ConsumerRecord<>(Topics.USER, 0, 0L, userId.toString(), value));
    }

    @Test
    void registrationProvisionsTheProfile() {
        UserRegistered event = new UserRegistered(userId, "jane@example.com", "Jane Doe");
        EventEnvelope<UserRegistered> envelope = EventEnvelope.of(event, "identity-service");

        deliver(json.writeValueAsString(envelope));

        verify(provisioning).onUserRegistered(envelope.eventId(), event);
    }

    @Test
    void deletionErasesTheProfile() {
        EventEnvelope<UserDeleted> envelope = EventEnvelope.of(new UserDeleted(userId), "identity-service");

        deliver(json.writeValueAsString(envelope));

        verify(provisioning).onUserDeleted(eq(envelope.eventId()), eq(new UserDeleted(userId)));
    }

    @Test
    void unknownTypesFromNewerProducersAreSkipped() {
        deliver("""
                {"eventId":"%s","type":"user.renamed","version":1,"occurredAt":"2026-12-16T10:00:00Z",
                 "source":"identity-service","data":{"userId":"%s"}}
                """.formatted(UUID.randomUUID(), userId));
        verifyNoInteractions(provisioning);
    }

    @Test
    void otherKnownEventsAreIgnored() {
        EventEnvelope<DomainEvent> envelope = EventEnvelope.of(
                new ProfileChanged(userId, Set.of(ProfileSection.BULLETS)), "profile-service");
        deliver(json.writeValueAsString(envelope));
        verifyNoInteractions(provisioning);
    }

    @Test
    void unknownFieldsDoNotBreakConsumption() {
        UUID eventId = UUID.randomUUID();
        deliver("""
                {"eventId":"%s","type":"user.deleted","version":1,"occurredAt":"2026-12-16T10:00:00Z",
                 "source":"identity-service","newTopLevel":true,"data":{"userId":"%s","reason":"gdpr"}}
                """.formatted(eventId, userId));
        verify(provisioning).onUserDeleted(eventId, new UserDeleted(userId));
    }
}
