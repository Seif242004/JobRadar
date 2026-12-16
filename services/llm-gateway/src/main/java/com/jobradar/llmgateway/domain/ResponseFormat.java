package com.jobradar.llmgateway.domain;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.Objects;
import tools.jackson.databind.JsonNode;

/**
 * What shape the answer must take: free text, or JSON matching a schema. Serialised as
 * {@code {"type":"text"}} or {@code {"type":"json_schema","name":"…","schema":{…}}}.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(ResponseFormat.Text.class),
    @JsonSubTypes.Type(ResponseFormat.JsonSchema.class)
})
public sealed interface ResponseFormat {

    Text TEXT = new Text();

    @JsonTypeName("text")
    record Text() implements ResponseFormat {}

    /**
     * @param name   a short identifier for the schema (some providers require one)
     * @param schema the JSON Schema the answer must satisfy
     */
    @JsonTypeName("json_schema")
    record JsonSchema(String name, JsonNode schema) implements ResponseFormat {
        public JsonSchema {
            Objects.requireNonNull(schema, "json_schema response format needs a schema");
            name = name == null || name.isBlank() ? "response" : name;
        }
    }
}
