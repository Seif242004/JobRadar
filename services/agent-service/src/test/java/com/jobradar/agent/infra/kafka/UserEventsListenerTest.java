package com.jobradar.agent.infra.kafka;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.jobradar.agent.application.UserDataEraser;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class UserEventsListenerTest {

    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();

    private final UserDataEraser eraser = mock(UserDataEraser.class);
    private final UserEventsListener listener = new UserEventsListener(new EventEnvelopeReader(JSON), eraser);

    private static ConsumerRecord<String, String> record(Object envelope) {
        return new ConsumerRecord<>(Topics.USER, 0, 0, "key", JSON.writeValueAsString(envelope));
    }

    @Test
    void erasesTheConversationsOfADeletedUser() {
        UUID user = UUID.randomUUID();
        EventEnvelope<UserDeleted> envelope = EventEnvelope.of(new UserDeleted(user), "identity-service");

        listener.onMessage(record(envelope));

        verify(eraser).onUserDeleted(envelope.eventId(), user);
    }

    @Test
    void ignoresOtherUserEventsAndUnknownTypes() {
        listener.onMessage(record(EventEnvelope.of(new UserRegistered(UUID.randomUUID(), "a@b.c", "A"),
                "identity-service")));
        listener.onMessage(new ConsumerRecord<>(Topics.USER, 0, 1, "key",
                "{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"user.future\",\"occurredAt\":\"2026-12-16T10:00:00Z\","
                        + "\"data\":{}}"));

        verify(eraser, never()).onUserDeleted(any(), any());
    }
}
