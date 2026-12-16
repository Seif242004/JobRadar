package com.jobradar.llmgateway.domain;

import java.util.Objects;
import tools.jackson.databind.JsonNode;

/**
 * A model's request to call one of the tools it was offered.
 *
 * @param id        correlates the call with the {@link Role#TOOL} message that answers it
 * @param name      the tool's name
 * @param arguments the arguments as a JSON object; if a model emits malformed JSON the raw text is kept as
 *                  a JSON string so the caller can decide what to do with it
 */
public record ToolCall(String id, String name, JsonNode arguments) {

    public ToolCall {
        Objects.requireNonNull(name, "tool call name");
    }
}
