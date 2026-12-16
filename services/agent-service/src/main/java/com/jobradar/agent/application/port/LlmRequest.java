package com.jobradar.agent.application.port;

import com.jobradar.agent.domain.chat.ChatMessage;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * A chat request in llm-gateway's shape.
 *
 * @param profile        task profile ({@code smart}, {@code fast}, …) or a pinned {@code provider/model}
 * @param tools          tools the model may call; empty to force a plain answer
 * @param responseFormat null for text, or {@code {"type":"json_schema","name":…,"schema":{…}}}
 */
public record LlmRequest(String profile, UUID userId, String purpose, List<ChatMessage> messages,
        List<ToolSpec> tools, JsonNode responseFormat, double temperature, int maxTokens) {

    public LlmRequest {
        messages = List.copyOf(messages);
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    /** A tool definition as the model sees it: name, description and JSON Schema of the arguments. */
    public record ToolSpec(String name, String description, JsonNode parameters) {}
}
