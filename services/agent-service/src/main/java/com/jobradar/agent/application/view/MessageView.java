package com.jobradar.agent.application.view;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * A message as the web app shows it. Tool messages are not listed on their own: each result is folded
 * into the assistant message that made the call, next to the call ({@code toolResults}), which is the
 * shape the chat UI renders as tool cards.
 *
 * @param role {@code user} or {@code assistant}
 */
public record MessageView(UUID id, String role, String content, List<ToolCallView> toolCalls,
        List<ToolResultView> toolResults, UUID runId, Instant createdAt) {

    public record ToolCallView(String id, String name, JsonNode arguments) {}

    /** @param result the card payload (the tool's data) */
    public record ToolResultView(String id, String name, boolean ok, String summary, JsonNode result) {}
}
