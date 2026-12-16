package com.jobradar.ingestion.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A source's connector-specific settings (the {@code source.config} jsonb column), for example
 * {@code {"boardToken": "gitlab", "companyName": "GitLab"}} for a Greenhouse board.
 */
public record SourceConfig(Map<String, Object> values) {

    public static final SourceConfig EMPTY = new SourceConfig(Map.of());

    public SourceConfig {
        values = values == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    public String string(String name) {
        Object value = values.get(name);
        if (value == null) {
            return null;
        }
        String text = value.toString().strip();
        return text.isEmpty() ? null : text;
    }

    public String string(String name, String fallback) {
        String value = string(name);
        return value == null ? fallback : value;
    }

    /** A required setting; the run fails with a clear message when it is missing. */
    public String require(String name) {
        String value = string(name);
        if (value == null) {
            throw new IllegalStateException("source config is missing '" + name + "'");
        }
        return value;
    }

    public int integer(String name, int fallback) {
        Object value = values.get(name);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString().strip());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    /** A list setting; a single string is split on commas, so {@code "Egypt, Remote"} works in YAML and env vars. */
    public List<String> strings(String name) {
        Object value = values.get(name);
        List<String> out = new ArrayList<>();
        if (value instanceof Iterable<?> items) {
            items.forEach(item -> addIfPresent(out, item));
        } else if (value instanceof Map<?, ?> indexed) {
            // Spring binds YAML lists inside a free-form map as {"0": .., "1": ..}.
            indexed.values().forEach(item -> addIfPresent(out, item));
        } else if (value != null) {
            for (String part : value.toString().split(",")) {
                addIfPresent(out, part);
            }
        }
        return out;
    }

    private static void addIfPresent(List<String> out, Object item) {
        if (item != null && !item.toString().isBlank()) {
            out.add(item.toString().strip());
        }
    }
}
