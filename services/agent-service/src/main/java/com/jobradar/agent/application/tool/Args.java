package com.jobradar.agent.application.tool;

import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Reading validated tool arguments. The schema has already checked types; these only unwrap values. */
public final class Args {

    private Args() {}

    public static String string(JsonNode args, String field) {
        return optionalString(args, field).orElseThrow(() -> new IllegalArgumentException(field + " is required"));
    }

    public static Optional<String> optionalString(JsonNode args, String field) {
        JsonNode node = args.path(field);
        return node.isString() && !node.asString().isBlank() ? Optional.of(node.asString().strip()) : Optional.empty();
    }

    public static UUID uuid(JsonNode args, String field) {
        return UUID.fromString(string(args, field));
    }

    public static Optional<UUID> optionalUuid(JsonNode args, String field) {
        return optionalString(args, field).map(UUID::fromString);
    }

    public static int integer(JsonNode args, String field, int defaultValue) {
        JsonNode node = args.path(field);
        return node.isIntegralNumber() ? node.asInt() : defaultValue;
    }
}
