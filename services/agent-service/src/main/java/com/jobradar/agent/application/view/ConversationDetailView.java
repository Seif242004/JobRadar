package com.jobradar.agent.application.view;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A conversation with its messages, as the chat page renders it. */
public record ConversationDetailView(UUID id, String title, String mode, Instant createdAt, Instant updatedAt,
        List<MessageView> messages) {

    public static ConversationDetailView of(ConversationView c, List<MessageView> messages) {
        return new ConversationDetailView(c.id(), c.title(), c.mode(), c.createdAt(), c.updatedAt(), messages);
    }
}
