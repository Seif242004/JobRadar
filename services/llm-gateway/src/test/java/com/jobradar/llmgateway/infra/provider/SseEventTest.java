package com.jobradar.llmgateway.infra.provider;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SseEventTest {

    @Test
    void parsesNamedMultiLineAndTrailingEvents() {
        var events = SseEvent.events(Stream.of(
                ": keep-alive", "event: message_start", "data: {\"a\":1}", "",
                "data: line one", "data: line two", "",
                "data:[DONE]")).toList();

        assertThat(events).containsExactly(
                new SseEvent("message_start", "{\"a\":1}"),
                new SseEvent(null, "line one\nline two"),
                new SseEvent(null, "[DONE]"));
    }

    @Test
    void ignoresBlankRuns() {
        assertThat(SseEvent.events(Stream.of("", "", "data: x", "", "")).toList())
                .containsExactly(new SseEvent(null, "x"));
    }
}
