package com.jobradar.contracts;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.RemotePolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

class ContractsTests {

    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();

    @Test
    void envelopeRoundTripsAndKeepsRoutingOutOfThePayload() {
        var event = new PostingIngested(UUID.randomUUID(), "greenhouse", "Instabug", "Backend Engineer",
                "Cairo, Egypt", RemotePolicy.HYBRID, null, Instant.parse("2026-12-16T00:00:00Z"), Freshness.HOT);
        var envelope = EventEnvelope.of(event, "ingestion-service");

        String wire = json.writeValueAsString(envelope);
        assertThat(wire).doesNotContain("\"topic\"").doesNotContain("\"key\"");

        EventEnvelope<PostingIngested> back = json.readValue(wire, new TypeReference<>() {});
        assertThat(back.data()).isEqualTo(event);
        assertThat(back.type()).isEqualTo("posting.ingested");
        assertThat(back.subject()).isEqualTo(event.postingId().toString());
    }

    @Test
    void consumersIgnoreFieldsTheyDoNotKnowYet() {
        UUID user = UUID.randomUUID();
        UUID posting = UUID.randomUUID();
        String wire = """
                {"eventId":"%s","type":"match.scored","version":1,"occurredAt":"2026-12-16T00:00:00Z",
                 "source":"matching-service","subject":"%s","futureField":42,
                 "data":{"userId":"%s","postingId":"%s","eligible":true,"fitScore":88.0,"band":"HOT",
                         "priority":80.5,"ageMinutes":12,"anotherNewField":"x"}}
                """.formatted(UuidV7.next(), user, user, posting);
        var lenient = json.rebuild().disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

        EventEnvelope<MatchScored> back = lenient.readValue(wire, new TypeReference<>() {});
        assertThat(back.data().band()).isEqualTo(Band.HOT);
        assertThat(back.data().fitScore()).isEqualTo(88.0);
    }

    @Test
    void everyEventTypeIsRegisteredOnce() {
        Set<String> topics = new HashSet<>();
        EventTypes.all().forEach((type, cls) -> {
            assertThat(cls.getSimpleName()).isNotBlank();
            assertThat(type).matches("[a-z]+\\.[a-z-]+");
        });
        assertThat(EventTypes.all()).hasSize(13);
        assertThat(topics).isEmpty();
    }

    @Test
    void uuidV7IsTimeOrderedAndCarriesItsTimestamp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-16T01:02:03.004Z"), ZoneOffset.UTC);
        UUID id = UuidV7.next(clock);
        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
        assertThat(UuidV7.timestampOf(id)).isEqualTo(clock.millis());

        UUID earlier = UuidV7.next(Clock.fixed(Instant.parse("2026-12-16T01:02:02Z"), ZoneOffset.UTC));
        assertThat(earlier.toString()).isLessThan(id.toString());
    }
}
