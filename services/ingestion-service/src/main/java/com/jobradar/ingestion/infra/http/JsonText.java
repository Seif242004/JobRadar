package com.jobradar.ingestion.infra.http;

import tools.jackson.databind.JsonNode;

/** Reads JSON fields the way every connector needs them. */
public final class JsonText {

    private JsonText() {}

    /** Text of a JSON field, or null when it is missing, JSON null or blank. */
    public static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String text = value.asString().strip();
        return text.isEmpty() ? null : text;
    }
}
