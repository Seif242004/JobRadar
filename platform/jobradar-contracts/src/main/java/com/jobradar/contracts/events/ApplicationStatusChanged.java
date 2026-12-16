package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** An application moved in its lifecycle, for example SENT to INTERVIEW. */
public record ApplicationStatusChanged(UUID userId, UUID applicationId, UUID postingId, ApplicationStatus from, ApplicationStatus to) implements DomainEvent {

    public static final String TYPE = "application.status-changed";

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
