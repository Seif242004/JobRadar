package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.Set;
import java.util.UUID;

/** Preferences, bullets or base CVs changed; matching re-embeds and re-scores. */
public record ProfileChanged(UUID userId, Set<ProfileSection> changed) implements DomainEvent {

    public static final String TYPE = "profile.changed";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String topic() {
        return Topics.PROFILE;
    }

    @Override
    public String key() {
        return userId.toString();
    }
}
