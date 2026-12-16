package com.jobradar.agent.infra.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.StringReader;
import org.junit.jupiter.api.Test;

class SseEventReaderTest {

    private static SseEventReader reader(String stream) {
        return new SseEventReader(new BufferedReader(new StringReader(stream)));
    }

    @Test
    void readsNamedEventsAndJoinsDataLines() {
        SseEventReader events = reader("""
                event: token
                data: {"text":"Hel"}

                : keep-alive

                event:done
                data: {"a":1,
                data: "b":2}

                """);

        assertThat(events.next()).isEqualTo(new SseEventReader.Event("token", "{\"text\":\"Hel\"}"));
        assertThat(events.next()).isEqualTo(new SseEventReader.Event("done", "{\"a\":1,\n\"b\":2}"));
        assertThat(events.next()).isNull();
    }

    @Test
    void anUnnamedEventIsAMessageAndALastEventNeedsNoBlankLine() {
        SseEventReader events = reader("data: plain\n\nid: 7\ndata: tail");

        assertThat(events.next()).isEqualTo(new SseEventReader.Event("message", "plain"));
        assertThat(events.next()).isEqualTo(new SseEventReader.Event("message", "tail"));
        assertThat(events.next()).isNull();
    }

    @Test
    void anEventNameWithoutDataIsDropped() {
        assertThat(reader("event: ping\n\nevent: token\ndata: x\n\n").next())
                .isEqualTo(new SseEventReader.Event("token", "x"));
    }
}
