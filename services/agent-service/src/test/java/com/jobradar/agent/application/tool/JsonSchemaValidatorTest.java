package com.jobradar.agent.application.tool;

import static com.jobradar.agent.testing.ScriptedLlmClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class JsonSchemaValidatorTest {

    private static final JsonNode SCHEMA = json("""
            {"type": "object", "additionalProperties": false, "required": ["postingId", "kind"],
             "properties": {
               "postingId": {"type": "string", "format": "uuid"},
               "kind": {"type": "string", "enum": ["SAVED", "SKIPPED"]},
               "limit": {"type": "integer", "minimum": 1, "maximum": 20},
               "query": {"type": "string", "minLength": 2, "maxLength": 5, "pattern": "^[a-z]+$"},
               "tags": {"type": "array", "minItems": 1, "maxItems": 2, "items": {"type": "string"}},
               "flag": {"type": ["boolean", "null"]}}}
            """);

    private final JsonSchemaValidator validator = new JsonSchemaValidator();

    private java.util.List<String> errors(String value) {
        return validator.validate(SCHEMA, json(value));
    }

    @Test
    void aValidValueHasNoErrors() {
        assertThat(errors("""
                {"postingId": "0193e0a0-0000-7000-8000-000000000001", "kind": "SAVED", "limit": 3, "query": "java",
                 "tags": ["a"], "flag": null}""")).isEmpty();
    }

    @Test
    void reportsMissingRequiredFields() {
        assertThat(errors("{\"kind\": \"SAVED\"}")).containsExactly("$.postingId: is required");
    }

    @Test
    void reportsWrongTypesEnumsAndUnknownArguments() {
        assertThat(errors("""
                {"postingId": 42, "kind": "LOVED", "extra": true}"""))
                .containsExactlyInAnyOrder("$.postingId: must be a string, got an integer",
                        "$.kind: must be one of [\"SAVED\",\"SKIPPED\"]", "$.extra: is not a known argument");
    }

    @Test
    void checksNumericBoundsAndIntegerness() {
        String id = "\"postingId\": \"0193e0a0-0000-7000-8000-000000000001\", \"kind\": \"SAVED\"";
        assertThat(errors("{" + id + ", \"limit\": 0}")).containsExactly("$.limit: must be >= 1");
        assertThat(errors("{" + id + ", \"limit\": 21}")).containsExactly("$.limit: must be <= 20");
        assertThat(errors("{" + id + ", \"limit\": 2.5}")).containsExactly("$.limit: must be an integer, got a number");
        assertThat(errors("{" + id + ", \"limit\": 3.0}")).isEmpty();
    }

    @Test
    void checksStringLengthPatternAndUuidFormat() {
        String kind = "\"kind\": \"SAVED\"";
        assertThat(errors("{\"postingId\": \"not-a-uuid\", " + kind + "}"))
                .singleElement().asString().contains("must be a UUID");
        String id = "\"postingId\": \"0193e0a0-0000-7000-8000-000000000001\", " + kind;
        assertThat(errors("{" + id + ", \"query\": \"a\"}")).containsExactly("$.query: must have at least 2 characters");
        assertThat(errors("{" + id + ", \"query\": \"abcdef\"}")).containsExactly("$.query: must have at most 5 characters");
        assertThat(errors("{" + id + ", \"query\": \"AB\"}")).containsExactly("$.query: must match ^[a-z]+$");
    }

    @Test
    void checksArraysAndTheirItems() {
        String id = "\"postingId\": \"0193e0a0-0000-7000-8000-000000000001\", \"kind\": \"SAVED\"";
        assertThat(errors("{" + id + ", \"tags\": []}")).containsExactly("$.tags: must have at least 1 items");
        assertThat(errors("{" + id + ", \"tags\": [\"a\", \"b\", \"c\"]}")).containsExactly("$.tags: must have at most 2 items");
        assertThat(errors("{" + id + ", \"tags\": [7]}")).containsExactly("$.tags[0]: must be a string, got an integer");
    }

    @Test
    void anExplicitNullForAnOptionalArgumentMeansNotGiven() {
        String id = "\"postingId\": \"0193e0a0-0000-7000-8000-000000000001\", \"kind\": \"SAVED\"";
        assertThat(errors("{" + id + ", \"limit\": null}")).isEmpty();
        assertThat(errors("{\"postingId\": null, \"kind\": \"SAVED\"}")).containsExactly("$.postingId: is required");
    }

    @Test
    void theWholeValueMustBeAnObject() {
        assertThat(errors("[]")).containsExactly("$: must be an object, got an array");
    }
}
