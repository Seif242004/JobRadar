package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** A user deleted their account. Every service erases all rows for this user. */
public record UserDeleted(UUID userId) implements DomainEvent {

    public static final String TYPE = "user.deleted";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String topic() {
        return Topics.USER;
    }

    @Override
    public String key() {
        return userId.toString();
    }
}
