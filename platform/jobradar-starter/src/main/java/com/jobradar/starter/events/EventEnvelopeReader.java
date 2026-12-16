package com.jobradar.starter.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.EventTypes;
import java.util.Optional;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns a raw Kafka record value into a typed envelope. Unknown event types (published by a newer
 * producer) are skipped rather than failing the consumer, and unknown fields are ignored, which is
 * what makes adding optional fields a compatible change.
 */
public class EventEnvelopeReader {

    private final JsonMapper json;

    public EventEnvelopeReader(JsonMapper json) {
        this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    /** Reads the envelope; empty when the type is not one this version of the contracts knows. */
    public Optional<EventEnvelope<DomainEvent>> read(String value) {
        JsonNode root = json.readTree(value);
        String type = root.path("type").asString();
        Optional<Class<? extends DomainEvent>> cls = EventTypes.classOf(type);
        if (cls.isEmpty()) {
            return Optional.empty();
        }
        DomainEvent data = json.treeToValue(root.path("data"), cls.get());
        EventEnvelope<DomainEvent> envelope = new EventEnvelope<>(
                json.treeToValue(root.path("eventId"), java.util.UUID.class),
                type,
                root.path("version").asInt(1),
                json.treeToValue(root.path("occurredAt"), java.time.Instant.class),
                root.path("source").asString(null),
                root.path("subject").asString(null),
                data);
        return Optional.of(envelope);
    }
}
