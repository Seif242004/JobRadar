package com.jobradar.llmgateway.infra.provider.gemini;

import com.jobradar.llmgateway.infra.provider.Json;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Gemini's {@code responseSchema} and function {@code parameters} accept an OpenAPI 3.0 subset of JSON
 * Schema and reject unknown keywords ({@code additionalProperties}, {@code $schema}, …). This keeps the
 * supported keywords and rewrites {@code "type": ["string", "null"]} to {@code nullable: true}.
 */
final class GeminiSchemas {

    private static final Set<String> KEEP = Set.of("type", "format", "description", "nullable", "enum", "items",
            "properties", "required", "minItems", "maxItems", "minimum", "maximum", "anyOf", "propertyOrdering",
            "minLength", "maxLength", "pattern", "title", "minProperties", "maxProperties");

    private GeminiSchemas() {}

    static JsonNode sanitize(JsonNode schema) {
        if (schema == null || !schema.isObject()) {
            return schema;
        }
        ObjectNode out = Json.object();
        for (Map.Entry<String, JsonNode> e : schema.properties()) {
            String key = e.getKey();
            JsonNode value = e.getValue();
            if (!KEEP.contains(key)) {
                continue;
            }
            switch (key) {
                case "type" -> {
                    if (value.isArray()) {
                        String type = null;
                        for (JsonNode t : value) {
                            if ("null".equals(t.asString())) {
                                out.put("nullable", true);
                            } else if (type == null) {
                                type = t.asString();
                            }
                        }
                        out.put("type", type == null ? "string" : type);
                    } else {
                        out.set("type", value);
                    }
                }
                case "properties" -> {
                    ObjectNode props = Json.object();
                    for (Map.Entry<String, JsonNode> p : value.properties()) {
                        props.set(p.getKey(), sanitize(p.getValue()));
                    }
                    out.set("properties", props);
                }
                case "items" -> out.set("items", sanitize(value));
                case "anyOf" -> {
                    ArrayNode any = Json.array();
                    value.values().forEach(v -> any.add(sanitize(v)));
                    out.set("anyOf", any);
                }
                default -> out.set(key, value);
            }
        }
        return out;
    }
}
