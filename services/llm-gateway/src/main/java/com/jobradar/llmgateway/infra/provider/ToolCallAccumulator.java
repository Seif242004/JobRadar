package com.jobradar.llmgateway.infra.provider;

import com.jobradar.llmgateway.domain.ToolCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * Joins streamed tool-call fragments. OpenAI-style and Cohere streams send a call's id and name first and
 * its JSON arguments in pieces, keyed by an index; callers of the gateway only ever see whole calls.
 */
public final class ToolCallAccumulator {

    private static final class Partial {
        String id;
        String name;
        final StringBuilder arguments = new StringBuilder();
    }

    private final Map<Integer, Partial> partials = new TreeMap<>();
    private final JsonMapper json;

    public ToolCallAccumulator(JsonMapper json) {
        this.json = json;
    }

    public void start(int index, String id, String name) {
        Partial p = partials.computeIfAbsent(index, i -> new Partial());
        if (id != null && !id.isEmpty()) {
            p.id = id;
        }
        if (name != null && !name.isEmpty()) {
            p.name = name;
        }
    }

    public void append(int index, String fragment) {
        if (fragment != null) {
            partials.computeIfAbsent(index, i -> new Partial()).arguments.append(fragment);
        }
    }

    public boolean isEmpty() {
        return partials.isEmpty();
    }

    /** Completes and removes the call at {@code index}, if any. */
    public List<ToolCall> drain(int index) {
        Partial p = partials.remove(index);
        return p == null || p.name == null ? List.of() : List.of(complete(index, p));
    }

    /** Completes and removes every pending call, in index order. */
    public List<ToolCall> drainAll() {
        List<ToolCall> calls = new ArrayList<>();
        partials.forEach((index, p) -> {
            if (p.name != null) {
                calls.add(complete(index, p));
            }
        });
        partials.clear();
        return calls;
    }

    private ToolCall complete(int index, Partial p) {
        String id = p.id != null ? p.id : "call_" + index;
        return new ToolCall(id, p.name, JsonArguments.parse(json, p.arguments.toString()));
    }
}
