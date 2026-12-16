package com.jobradar.agent.application.view;

import com.jobradar.agent.domain.Conversation;
import java.time.Instant;
import java.util.UUID;

/** A conversation in the list. */
public record ConversationView(UUID id, String title, String mode, Instant createdAt, Instant updatedAt) {

    public static ConversationView of(Conversation c) {
        return new ConversationView(c.id(), c.title(), c.mode().name(), c.createdAt(), c.updatedAt());
    }
}
