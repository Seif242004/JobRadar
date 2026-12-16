package com.jobradar.llmgateway.infra.provider;

import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Small helpers for building and reading wire JSON trees. */
public final class Json {

    private Json() {}

    public static ObjectNode object() {
        return JsonNodeFactory.instance.objectNode();
    }

    public static JsonNode string(String value) {
        return JsonNodeFactory.instance.stringNode(value);
    }

    public static ArrayNode array() {
        return JsonNodeFactory.instance.arrayNode();
    }

    /** Merges configured per-model fields into a request body; configuration wins over defaults. */
    public static void merge(ObjectNode body, Map<String, Object> extra, JsonMapper json) {
        extra.forEach((key, value) -> body.set(key, json.valueToTree(value)));
    }

    /** The node's text, or empty for missing/null/non-string nodes. */
    public static String text(JsonNode node) {
        return node != null && node.isString() ? node.asString() : "";
    }

    public static float[] floats(JsonNode array) {
        float[] values = new float[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = (float) array.get(i).asDouble();
        }
        return values;
    }

    public static ArrayNode strings(Iterable<String> values) {
        ArrayNode array = array();
        values.forEach(array::add);
        return array;
    }
}
