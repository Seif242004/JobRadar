package com.jobradar.tailoring.infra.kafka;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.starter.events.EventEnvelopeReader;
import com.jobradar.tailoring.application.AutoTailoring;
import com.jobradar.tailoring.application.UserErasure;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The listeners route each known event to its use case, once per event ID, and ignore the rest. */
class EventListenersTest {

    private static final UUID EVENT = UUID.fromString("0193e0a0-0000-7000-8000-00000000eee1");
    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final UUID POSTING = UUID.fromString("0193e0a0-0000-7000-8000-0000000000f1");

    private final EventEnvelopeReader reader = new EventEnvelopeReader(JsonMapper.builder().build());
    private final IdempotentHandler handler = mock(IdempotentHandler.class);
    private final AutoTailoring autoTailoring = mock(AutoTailoring.class);
    private final UserErasure erasure = mock(UserErasure.class);

    EventListenersTest() {
        // First delivery: run the work.
        when(handler.runOnce(any(), any())).thenAnswer(inv -> {
            inv.<Runnable>getArgument(1).run();
            return true;
        });
    }

    private static ConsumerRecord<String, String> record(String topic, String type, String data) {
        return new ConsumerRecord<>(topic, 0, 0, USER.toString(), """
                {"eventId":"%s","type":"%s","version":1,"occurredAt":"2026-12-16T10:00:00Z",
                 "source":"test","subject":"%s","data":%s}""".formatted(EVENT, type, USER, data));
    }

    @Test
    void matchScoredGoesToAutoTailoringOncePerEvent() {
        new MatchEventsListener(reader, handler, autoTailoring).onMessage(record(Topics.MATCH, MatchScored.TYPE, """
                {"userId":"%s","postingId":"%s","eligible":true,"fitScore":82.0,"rankerScore":0.7,"band":"HOT",
                 "priority":0.9,"reason":"fit","ageMinutes":3}""".formatted(USER, POSTING)));

        verify(handler).runOnce(eq(EVENT), any());
        verify(autoTailoring).onMatchScored(new MatchScored(USER, POSTING, true, 82.0, 0.7, Band.HOT, 0.9, "fit", 3));
    }

    @Test
    void aRedeliveredEventDoesNothing() {
        IdempotentHandler seen = mock(IdempotentHandler.class);
        when(seen.runOnce(any(), any())).thenReturn(false);
        new MatchEventsListener(reader, seen, autoTailoring).onMessage(record(Topics.MATCH, MatchScored.TYPE, """
                {"userId":"%s","postingId":"%s","eligible":true,"band":"HOT","priority":0.9,"ageMinutes":3}"""
                .formatted(USER, POSTING)));
        verifyNoInteractions(autoTailoring);
    }

    @Test
    void unknownEventTypesAreSkipped() {
        new MatchEventsListener(reader, handler, autoTailoring)
                .onMessage(record(Topics.MATCH, "match.something-new", "{}"));
        verifyNoInteractions(handler, autoTailoring);
    }

    @Test
    void userDeletedErasesTheUser() {
        new UserEventsListener(reader, handler, erasure).onMessage(record(Topics.USER, UserDeleted.TYPE,
                "{\"userId\":\"%s\"}".formatted(USER)));
        verify(erasure).erase(USER);
    }
}
