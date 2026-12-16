package com.jobradar.llmgateway.domain;

import java.util.Objects;
import tools.jackson.databind.JsonNode;

/**
 * A function the model may call.
 *
 * @param name        unique within a request
 * @param description tells the model when to use it
 * @param parameters  JSON Schema of the arguments object
 */
public record ToolDefinition(String name, String description, JsonNode parameters) {

    public ToolDefinition {
        Objects.requireNonNull(name, "tool name");
        description = description == null ? "" : description;
    }
}
