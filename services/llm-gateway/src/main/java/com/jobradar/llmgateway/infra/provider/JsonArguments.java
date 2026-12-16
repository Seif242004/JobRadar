package com.jobradar.llmgateway.infra.provider;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/** Tool-call arguments arrive as JSON text on most wires; models sometimes produce invalid JSON. */
public final class JsonArguments {

    private JsonArguments() {}

    /** Parses the arguments; empty becomes {@code {}}, and unparseable text is kept as a JSON string. */
    public static JsonNode parse(JsonMapper json, String raw) {
        if (raw == null || raw.isBlank()) {
            return JsonNodeFactory.instance.objectNode();
        }
        try {
            return json.readTree(raw);
        } catch (RuntimeException e) {
            return JsonNodeFactory.instance.stringNode(raw);
        }
    }

    /** Arguments as JSON text, for wires that carry them as a string. */
    public static String text(JsonMapper json, JsonNode arguments) {
        if (arguments == null || arguments.isNull() || arguments.isMissingNode()) {
            return "{}";
        }
        return arguments.isString() ? arguments.asString() : json.writeValueAsString(arguments);
    }

    /** Arguments as an object, for wires that carry them as JSON (Anthropic, Gemini, Ollama). */
    public static JsonNode object(JsonMapper json, JsonNode arguments) {
        if (arguments == null || arguments.isNull() || arguments.isMissingNode()) {
            return JsonNodeFactory.instance.objectNode();
        }
        if (arguments.isString()) {
            JsonNode parsed = parse(json, arguments.asString());
            return parsed.isObject() ? parsed : JsonNodeFactory.instance.objectNode().set("value", parsed);
        }
        return arguments;
    }
}
