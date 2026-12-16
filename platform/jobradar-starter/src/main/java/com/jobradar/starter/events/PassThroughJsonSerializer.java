package com.jobradar.starter.events;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.common.serialization.Serializer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Kafka value serializer that never double-encodes. Spring Modulith's externalizer hands the
 * producer JSON that is already rendered to bytes; a JSON serializer would wrap those bytes again
 * as a base64 string that no consumer can read. Bytes and strings therefore pass through as they
 * are, and anything else (a dead-letter record, a direct send) is rendered as JSON.
 */
public class PassThroughJsonSerializer implements Serializer<Object> {

    private static final JsonMapper MAPPER = JsonMapper.builder().findAndAddModules().build();

    @Override
    public byte[] serialize(String topic, Object data) {
        return switch (data) {
            case null -> null;
            case byte[] bytes -> bytes;
            case String text -> text.getBytes(StandardCharsets.UTF_8);
            default -> MAPPER.writeValueAsBytes(data);
        };
    }
}
