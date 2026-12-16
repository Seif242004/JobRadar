package com.jobradar.agent.application.tool;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a tool returns: whether it worked, a one-line summary for the tool card, and the data. The same
 * data goes to the model (wrapped as data, truncated to a budget) and to the web app, which renders known
 * shapes as cards (posting lists, a proposed application, drafts).
 */
public record ToolResult(boolean ok, String summary, JsonNode data) {

    public ToolResult {
        data = data == null ? JsonNodeFactory.instance.objectNode() : data;
    }

    public static ToolResult ok(String summary, JsonNode data) {
        return new ToolResult(true, summary, data);
    }

    /** A failure the model should read and act on: {@code {"error": code, "message": …}}. */
    public static ToolResult error(String code, String message) {
        ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("error", code);
        data.put("message", message);
        return new ToolResult(false, message, data);
    }
}
