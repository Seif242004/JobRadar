package com.jobradar.agent.application.view;

import com.jobradar.agent.application.tool.Tool;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** A tool as {@code GET /tools} describes it: what the model is offered, and what it may do. */
public record ToolView(String name, String description, String risk, List<String> modes, JsonNode parameters) {

    public static ToolView of(Tool tool) {
        return new ToolView(tool.name(), tool.description(), tool.risk().name(),
                tool.modes().stream().map(Enum::name).sorted().toList(), tool.parameters());
    }
}
