package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** The user approved an application. Only now may anything be sent in their name. */
public record ApplicationApproved(UUID userId, UUID applicationId, UUID postingId) implements DomainEvent {

    public static final String TYPE = "application.approved";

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
