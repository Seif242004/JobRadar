package com.jobradar.agent.application.agent;

import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.chat.ChatMessage;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Everything one run of the loop needs.
 *
 * @param systemPrompt the rendered system prompt for this run (rebuilt every run, never stored)
 * @param history      earlier messages of the conversation, oldest first; the loop trims them to budget
 * @param userMessage  what the user just wrote
 */
public record RunInput(UUID userId, UUID conversationId, UUID runId, ConversationMode mode, String systemPrompt,
        List<ChatMessage> history, String userMessage, Cancellation cancellation) {

    public RunInput {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(userMessage, "userMessage");
        mode = mode == null ? ConversationMode.GENERAL : mode;
        history = history == null ? List.of() : List.copyOf(history);
        cancellation = cancellation == null ? Cancellation.none() : cancellation;
    }
}
