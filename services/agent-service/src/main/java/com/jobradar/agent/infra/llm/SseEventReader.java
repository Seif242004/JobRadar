package com.jobradar.agent.infra.llm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * A minimal Server-Sent Events parser (the parts of the WHATWG format llm-gateway uses): {@code event:}
 * names the event, {@code data:} lines are joined with newlines, a blank line ends the event, and lines
 * starting with {@code :} are comments (keep-alives). An event without a name is a {@code message}.
 */
final class SseEventReader {

    record Event(String name, String data) {}

    private final BufferedReader reader;

    SseEventReader(BufferedReader reader) {
        this.reader = reader;
    }

    /** The next event, or null at the end of the stream. */
    Event next() {
        String name = null;
        StringBuilder data = null;
        try {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isEmpty()) {
                    if (data != null) {
                        return new Event(name == null ? "message" : name, data.toString());
                    }
                    name = null;
                    continue;
                }
                if (line.startsWith(":")) {
                    continue;
                }
                int colon = line.indexOf(':');
                String field = colon < 0 ? line : line.substring(0, colon);
                String value = colon < 0 ? "" : line.substring(colon + 1);
                if (value.startsWith(" ")) {
                    value = value.substring(1);
                }
                switch (field) {
                    case "event" -> name = value;
                    case "data" -> data = data == null ? new StringBuilder(value) : data.append('\n').append(value);
                    default -> { /* id, retry: not used */ }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // A last event without its blank line still counts.
        return data == null ? null : new Event(name == null ? "message" : name, data.toString());
    }
}
