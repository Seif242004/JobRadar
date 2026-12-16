package com.jobradar.llmgateway.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;

/**
 * Whether and which tool the model must call. {@code AUTO} lets the model decide, {@code REQUIRED} forces
 * some tool, {@code TOOL} forces the named one and {@code NONE} forbids tools for this turn.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ToolChoice(Mode mode, String name) {

    public enum Mode { AUTO, NONE, REQUIRED, TOOL }

    public static final ToolChoice AUTO = new ToolChoice(Mode.AUTO, null);

    public ToolChoice {
        Objects.requireNonNull(mode, "tool choice mode");
        if (mode == Mode.TOOL && (name == null || name.isBlank())) {
            throw new IllegalArgumentException("toolChoice of mode TOOL needs a tool name");
        }
    }

    public static ToolChoice tool(String name) {
        return new ToolChoice(Mode.TOOL, name);
    }
}
