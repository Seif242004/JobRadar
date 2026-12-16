package com.jobradar.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Wire format of every Kafka message.
 *
 * @param eventId    unique per event; consumers use it for idempotency
 * @param type       event type such as {@code match.scored}
 * @param version    payload schema version
 * @param occurredAt when the fact happened (not when it was published)
 * @param source     producing service
 * @param subject    aggregate reference, for example {@code posting:<id>}
 * @param data       the event payload
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventEnvelope<T>(
        UUID eventId, String type, int version, Instant occurredAt, String source, String subject, T data) {

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    /** Wraps an event produced now by {@code source}. */
    public static <T extends DomainEvent> EventEnvelope<T> of(T event, String source) {
        return new EventEnvelope<>(
                UuidV7.next(), event.type(), event.version(), Instant.now(), source, event.key(), event);
    }
}
