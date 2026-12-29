package com.jobradar.agent.application.tools;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Building the compact JSON views tools return: only the fields the model and the cards need. */
final class Json {

    private Json() {}

    static ObjectNode object() {
        return JsonNodeFactory.instance.objectNode();
    }

    static ArrayNode array() {
        return JsonNodeFactory.instance.arrayNode();
    }

    /** Copies the named fields of {@code source} that are present and not null. */
    static ObjectNode pick(JsonNode source, String... fields) {
        ObjectNode out = object();
        for (String field : fields) {
            JsonNode value = source.get(field);
            if (value != null && !value.isNull()) {
                out.set(field, value);
            }
        }
        return out;
    }

    static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    /** The {@code items} array of a page or list response, or the response itself when it is an array. */
    static JsonNode items(JsonNode response) {
        if (response == null) {
            return array();
        }
        if (response.isArray()) {
            return response;
        }
        JsonNode items = response.path("items");
        return items.isArray() ? items : array();
    }

    /** Whether a model repeated the mark llm-gateway puts where it took a contact detail out. */
    static boolean hasHiddenContact(JsonNode items, String field) {
        for (JsonNode item : items) {
            if (item.path(field).asString("").contains("[contact")) {
                return true;
            }
        }
        return false;
    }

    static final String HIDDEN_CONTACT = "A text holds a mark where an email address, phone number or link was taken "
            + "out before you saw it. Leave that part out; the user keeps contact details in the CV studio.";

    static String cut(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        return text.substring(0, max - 1) + "…";
    }
}
