package com.jobradar.agent.application.tool;

import com.jobradar.agent.application.port.LlmRequest.ToolSpec;
import com.jobradar.agent.domain.ConversationMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Every tool the agent has. The guardrail against acting in the user's name is structural: the registry
 * refuses a tool whose name says it sends, approves, submits or confirms, so such a tool cannot be added
 * by accident (an architecture test checks the same from the outside).
 */
public final class ToolRegistry {

    private static final Pattern NAME = Pattern.compile("^[a-z][a-z0-9_]{0,63}$");
    private static final Pattern FORBIDDEN = Pattern.compile("approve|send|submit|confirm|accept");

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry(List<? extends Tool> tools) {
        tools.stream().sorted(Comparator.comparing(Tool::name)).forEach(this::register);
    }

    private void register(Tool tool) {
        if (!NAME.matcher(tool.name()).matches()) {
            throw new IllegalArgumentException("tool name '" + tool.name() + "' must be snake_case");
        }
        if (FORBIDDEN.matcher(tool.name()).find()) {
            throw new IllegalArgumentException("tool '" + tool.name() + "' would act in the user's name; "
                    + "the agent only proposes, the user approves in the web app");
        }
        if (tools.putIfAbsent(tool.name(), tool) != null) {
            throw new IllegalArgumentException("two tools are named '" + tool.name() + "'");
        }
    }

    public List<Tool> all() {
        return List.copyOf(tools.values());
    }

    public Optional<Tool> find(String name) {
        return Optional.ofNullable(name == null ? null : tools.get(name));
    }

    /** The tools offered in a conversation of this mode, as the model sees them. */
    public List<ToolSpec> definitionsFor(ConversationMode mode) {
        return tools.values().stream()
                .filter(t -> t.modes().contains(mode))
                .map(t -> new ToolSpec(t.name(), t.description(), t.parameters()))
                .toList();
    }
}
