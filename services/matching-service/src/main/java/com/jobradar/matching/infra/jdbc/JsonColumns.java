package com.jobradar.matching.infra.jdbc;

import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** jsonb columns are written as JSON text with a {@code ::jsonb} cast and read back through Jackson. */
@Component
class JsonColumns {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final JsonMapper json;

    JsonColumns(JsonMapper json) {
        this.json = json;
    }

    String write(Object value) {
        return json.writeValueAsString(value);
    }

    <T> T read(String text, Class<T> type) {
        return text == null ? null : json.readValue(text, type);
    }

    <T> T read(String text, TypeReference<T> type) {
        return text == null ? null : json.readValue(text, type);
    }

    Map<String, Object> readMap(String text) {
        return text == null ? Map.of() : json.readValue(text, MAP);
    }
}
