package com.jobradar.agent.domain.chat;

import java.util.Objects;
import tools.jackson.databind.JsonNode;

/**
 * The model asked to call a tool.
 *
 * @param id        correlates the call with the tool message that answers it
 * @param arguments a JSON object, or whatever malformed value the model produced (validation rejects it)
 */
public record ToolCall(String id, String name, JsonNode arguments) {

    public ToolCall {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
