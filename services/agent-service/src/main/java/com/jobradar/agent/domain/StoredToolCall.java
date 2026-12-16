package com.jobradar.agent.domain;

import tools.jackson.databind.JsonNode;

/** A tool call as kept in {@code message.tool_calls}: the model's call ID, the tool and its arguments. */
public record StoredToolCall(String id, String name, JsonNode arguments) {}
