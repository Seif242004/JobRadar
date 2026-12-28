package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.time.Instant;
import java.util.UUID;

/** An interview the user planned is within a day. Published once for each time they set. */
public record InterviewSoon(UUID userId, UUID applicationId, UUID postingId, Instant interviewAt) implements DomainEvent {

    public static final String TYPE = "application.interview-soon";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String topic() {
        return Topics.APPLICATION;
    }

    @Override
    public String key() {
        return userId.toString();
    }
}
