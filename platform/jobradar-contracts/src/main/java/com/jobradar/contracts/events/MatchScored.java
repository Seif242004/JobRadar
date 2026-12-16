package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** Matching decided how relevant a posting is for one user. {@code fitScore} is null when no embedding exists yet. */
public record MatchScored(UUID userId, UUID postingId, boolean eligible, Double fitScore, Double rankerScore, Band band, double priority, String reason, long ageMinutes) implements DomainEvent {

    public static final String TYPE = "match.scored";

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
