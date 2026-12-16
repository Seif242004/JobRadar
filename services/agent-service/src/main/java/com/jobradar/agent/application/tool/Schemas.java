package com.jobradar.agent.application.tool;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Tools declare their argument schemas as JSON text blocks, which read like the JSON Schema they are. */
public final class Schemas {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Schemas() {}

    public static JsonNode parse(String json) {
        return JSON.readTree(json);
    }
}
