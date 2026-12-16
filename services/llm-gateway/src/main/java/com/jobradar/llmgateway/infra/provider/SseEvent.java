package com.jobradar.llmgateway.infra.provider;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * One Server-Sent Event. {@link #events} turns a line stream into events lazily, following the SSE rules
 * that matter here: {@code event:} and {@code data:} fields, multi-line data joined with newlines, comment
 * lines ignored, and a blank line dispatching the event.
 */
public record SseEvent(String event, String data) {

    public static Stream<SseEvent> events(Stream<String> lines) {
        Accumulator accumulator = new Accumulator();
        // concat closes both inputs when the result is closed, which closes the HTTP body.
        return Stream.concat(lines.flatMap(accumulator::line), Stream.of(accumulator).flatMap(Accumulator::flush));
    }

    private static final class Accumulator {
        private String event;
        private final List<String> data = new ArrayList<>();

        Stream<SseEvent> line(String line) {
            if (line.isEmpty()) {
                return flush();
            }
            if (line.startsWith(":")) {
                return Stream.empty();
            }
            int colon = line.indexOf(':');
            String field = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            switch (field) {
                case "event" -> event = value;
                case "data" -> data.add(value);
                default -> { }
            }
            return Stream.empty();
        }

        Stream<SseEvent> flush() {
            if (data.isEmpty()) {
                event = null;
                return Stream.empty();
            }
            SseEvent dispatched = new SseEvent(event, String.join("\n", data));
            event = null;
            data.clear();
            return Stream.of(dispatched);
        }
    }
}
