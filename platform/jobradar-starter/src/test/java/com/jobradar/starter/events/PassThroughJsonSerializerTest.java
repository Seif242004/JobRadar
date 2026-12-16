package com.jobradar.starter.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PassThroughJsonSerializerTest {

    private final PassThroughJsonSerializer serializer = new PassThroughJsonSerializer();

    @Test
    void bytesFromTheOutboxAreNotWrappedAgain() {
        byte[] json = "{\"type\":\"user.registered\"}".getBytes(StandardCharsets.UTF_8);
        assertThat(serializer.serialize("t", json)).isSameAs(json);
    }

    @Test
    void stringsAreWrittenAsUtf8() {
        assertThat(new String(serializer.serialize("t", "{\"a\":\"é\"}"), StandardCharsets.UTF_8))
                .isEqualTo("{\"a\":\"é\"}");
    }

    @Test
    void objectsAreRenderedAsJson() {
        assertThat(new String(serializer.serialize("t", Map.of("a", 1)), StandardCharsets.UTF_8))
                .isEqualTo("{\"a\":1}");
    }

    @Test
    void nullStaysNull() {
        assertThat(serializer.serialize("t", null)).isNull();
    }
}
