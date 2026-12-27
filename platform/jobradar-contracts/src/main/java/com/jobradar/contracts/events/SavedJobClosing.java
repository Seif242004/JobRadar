package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.time.Instant;
import java.util.UUID;

/** A job the user saved closes soon. Published once per user and posting. */
public record SavedJobClosing(UUID userId, UUID postingId, Instant deadline) implements DomainEvent {

    public static final String TYPE = "match.saved-closing";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String topic() {
        return Topics.MATCH;
    }

    @Override
    public String key() {
        return userId.toString();
    }
}
