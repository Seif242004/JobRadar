package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** An application was proposed (by the user or by the agent) and waits for approval. */
public record ApplicationProposed(UUID userId, UUID applicationId, UUID postingId, ApplyChannel channel) implements DomainEvent {

    public static final String TYPE = "application.proposed";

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
