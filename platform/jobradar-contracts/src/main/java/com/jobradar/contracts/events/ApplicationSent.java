package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.time.Instant;
import java.util.UUID;

/** An approved application left the system (email sent, or the user applied on the site). */
public record ApplicationSent(UUID userId, UUID applicationId, UUID postingId, Instant sentAt) implements DomainEvent {

    public static final String TYPE = "application.sent";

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
