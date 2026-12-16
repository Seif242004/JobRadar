package com.jobradar.agent.application.tool;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Validates tool arguments against the subset of JSON Schema the tools use: {@code type} (one or a list),
 * {@code properties}, {@code required}, {@code additionalProperties: false}, {@code enum},
 * {@code minimum}/{@code maximum}, {@code minLength}/{@code maxLength}, {@code pattern},
 * {@code format: uuid}, and {@code items}/{@code minItems}/{@code maxItems}.
 *
 * <p>Models get arguments wrong in ordinary ways (a missing field, a number as a string, an invented enum
 * value). The errors are written for the model: they go back to it as the tool result so it can retry.
 */
public final class JsonSchemaValidator {

    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /** Every problem found, as {@code "$.path: message"}; empty when the value is valid. */
    public List<String> validate(JsonNode schema, JsonNode value) {
        List<String> errors = new ArrayList<>();
        validate(schema, value, "$", errors);
        return errors;
    }

    private void validate(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (schema == null || schema.isMissingNode() || !schema.isObject()) {
            return;
        }
        if (value == null || value.isMissingNode()) {
            errors.add(path + ": is missing");
            return;
        }
        if (schema.has("type") && !matchesType(schema.get("type"), value)) {
            errors.add(path + ": must be " + describeType(schema.get("type")) + ", got " + typeOf(value));
            return;
        }
        if (schema.has("enum") && !contains(schema.get("enum"), value)) {
            errors.add(path + ": must be one of " + schema.get("enum"));
        }
        if (value.isString()) {
            validateString(schema, value.asString(), path, errors);
        } else if (value.isNumber()) {
            validateNumber(schema, value.asDouble(), path, errors);
        } else if (value.isArray()) {
            validateArray(schema, value, path, errors);
        } else if (value.isObject()) {
            validateObject(schema, value, path, errors);
        }
    }

    private void validateString(JsonNode schema, String text, String path, List<String> errors) {
        int length = text.codePointCount(0, text.length());
        if (schema.has("minLength") && length < schema.get("minLength").asInt()) {
            errors.add(path + ": must have at least " + schema.get("minLength").asInt() + " characters");
        }
        if (schema.has("maxLength") && length > schema.get("maxLength").asInt()) {
            errors.add(path + ": must have at most " + schema.get("maxLength").asInt() + " characters");
        }
        if (schema.has("pattern") && !Pattern.compile(schema.get("pattern").asString()).matcher(text).find()) {
            errors.add(path + ": must match " + schema.get("pattern").asString());
        }
        if ("uuid".equals(schema.path("format").asString(null)) && !UUID_PATTERN.matcher(text).matches()) {
            errors.add(path + ": must be a UUID such as 0193e0a0-0000-7000-8000-000000000001");
        }
    }

    private void validateNumber(JsonNode schema, double number, String path, List<String> errors) {
        if (schema.has("minimum") && number < schema.get("minimum").asDouble()) {
            errors.add(path + ": must be >= " + schema.get("minimum"));
        }
        if (schema.has("maximum") && number > schema.get("maximum").asDouble()) {
            errors.add(path + ": must be <= " + schema.get("maximum"));
        }
    }

    private void validateArray(JsonNode schema, JsonNode array, String path, List<String> errors) {
        if (schema.has("minItems") && array.size() < schema.get("minItems").asInt()) {
            errors.add(path + ": must have at least " + schema.get("minItems").asInt() + " items");
        }
        if (schema.has("maxItems") && array.size() > schema.get("maxItems").asInt()) {
            errors.add(path + ": must have at most " + schema.get("maxItems").asInt() + " items");
        }
        if (schema.has("items")) {
            for (int i = 0; i < array.size(); i++) {
                validate(schema.get("items"), array.get(i), path + "[" + i + "]", errors);
            }
        }
    }

    private void validateObject(JsonNode schema, JsonNode object, String path, List<String> errors) {
        JsonNode properties = schema.path("properties");
        if (schema.has("required")) {
            for (JsonNode name : schema.get("required")) {
                JsonNode field = object.get(name.asString());
                if (field == null || field.isNull()) {
                    errors.add(path + "." + name.asString() + ": is required");
                }
            }
        }
        boolean closed = schema.path("additionalProperties").isBoolean() && !schema.get("additionalProperties").asBoolean();
        for (Iterator<Map.Entry<String, JsonNode>> it = object.properties().iterator(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> field = it.next();
            JsonNode propertySchema = properties.get(field.getKey());
            if (propertySchema == null) {
                if (closed) {
                    errors.add(path + "." + field.getKey() + ": is not a known argument");
                }
            } else if (!field.getValue().isNull()) {
                // An explicit null for an optional argument means "not given", which models do often.
                validate(propertySchema, field.getValue(), path + "." + field.getKey(), errors);
            }
        }
    }

    private static boolean matchesType(JsonNode type, JsonNode value) {
        if (type.isArray()) {
            for (JsonNode t : type) {
                if (matchesType(t.asString(), value)) {
                    return true;
                }
            }
            return false;
        }
        return matchesType(type.asString(), value);
    }

    private static boolean matchesType(String type, JsonNode value) {
        return switch (type) {
            case "string" -> value.isString();
            case "integer" -> value.isIntegralNumber() || (value.isNumber() && value.asDouble() == Math.rint(value.asDouble()));
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "null" -> value.isNull();
            default -> true;
        };
    }

    private static String describeType(JsonNode type) {
        if (type.isArray()) {
            List<String> names = new ArrayList<>();
            type.forEach(t -> names.add(t.asString()));
            return String.join(" or ", names);
        }
        return "a" + ("integer".equals(type.asString()) || "object".equals(type.asString())
                || "array".equals(type.asString()) ? "n " : " ") + type.asString();
    }

    private static String typeOf(JsonNode value) {
        if (value.isString()) {
            return "a string";
        }
        if (value.isIntegralNumber()) {
            return "an integer";
        }
        if (value.isNumber()) {
            return "a number";
        }
        if (value.isBoolean()) {
            return "a boolean";
        }
        if (value.isArray()) {
            return "an array";
        }
        if (value.isObject()) {
            return "an object";
        }
        return "null";
    }

    private static boolean contains(JsonNode options, JsonNode value) {
        for (JsonNode option : options) {
            if (option.equals(value)) {
                return true;
            }
        }
        return false;
    }
}
