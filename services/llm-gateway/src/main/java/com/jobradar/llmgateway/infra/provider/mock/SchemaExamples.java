package com.jobradar.llmgateway.infra.provider.mock;

import com.jobradar.llmgateway.infra.provider.Json;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Builds a small value that satisfies a JSON Schema, so mock JSON answers parse in callers' code. */
final class SchemaExamples {

    private SchemaExamples() {}

    static JsonNode example(JsonNode schema) {
        if (schema == null || !schema.isObject()) {
            return Json.string("example");
        }
        if (schema.has("const")) {
            return schema.get("const");
        }
        if (schema.path("enum").isArray() && !schema.path("enum").isEmpty()) {
            return schema.path("enum").get(0);
        }
        for (String combinator : new String[] {"anyOf", "oneOf", "allOf"}) {
            if (schema.path(combinator).isArray() && !schema.path(combinator).isEmpty()) {
                return example(schema.path(combinator).get(0));
            }
        }
        String type = schema.path("type").isArray() ? schema.path("type").get(0).asString() : schema.path("type").asString("");
        if (type.isEmpty() && schema.has("properties")) {
            type = "object";
        }
        return switch (type) {
            case "object" -> {
                ObjectNode object = Json.object();
                for (Map.Entry<String, JsonNode> property : schema.path("properties").properties()) {
                    object.set(property.getKey(), example(property.getValue()));
                }
                yield object;
            }
            case "array" -> {
                ArrayNode array = Json.array();
                int count = Math.max(1, schema.path("minItems").asInt(1));
                for (int i = 0; i < count; i++) {
                    array.add(example(schema.path("items")));
                }
                yield array;
            }
            case "integer" -> JsonNodeFactory.instance.numberNode(schema.path("minimum").asLong(0));
            case "number" -> JsonNodeFactory.instance.numberNode(schema.path("minimum").asDouble(0.0));
            case "boolean" -> JsonNodeFactory.instance.booleanNode(false);
            case "null" -> JsonNodeFactory.instance.nullNode();
            default -> Json.string(schema.path("format").asString("").equals("date") ? "2026-01-01" : "example");
        };
    }
}
