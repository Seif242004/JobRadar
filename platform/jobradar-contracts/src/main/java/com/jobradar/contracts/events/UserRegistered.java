package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** A user accepted an invite and created an account. Profile creates an empty profile. */
public record UserRegistered(UUID userId, String email, String displayName) implements DomainEvent {

    public static final String TYPE = "user.registered";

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
