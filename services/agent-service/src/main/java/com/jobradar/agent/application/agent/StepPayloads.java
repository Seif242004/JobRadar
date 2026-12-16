package com.jobradar.agent.application.agent;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps {@code agent_step} payloads bounded. A payload over the limit is replaced by a preview of its
 * JSON text, which is still enough to see what a step did when debugging.
 */
final class StepPayloads {

    private StepPayloads() {}

    static JsonNode bounded(JsonNode payload, int maxChars) {
        if (payload == null) {
            return null;
        }
        String text = payload.toString();
        if (text.length() <= maxChars) {
            return payload;
        }
        ObjectNode preview = JsonNodeFactory.instance.objectNode();
        preview.put("truncated", true);
        preview.put("originalChars", text.length());
        preview.put("preview", text.substring(0, Math.max(0, maxChars)));
        return preview;
    }
}
