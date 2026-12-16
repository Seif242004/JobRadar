package com.jobradar.agent.application.agent;

import com.jobradar.agent.application.tool.ToolOutcome;
import com.jobradar.agent.domain.StepKind;
import com.jobradar.agent.domain.chat.ToolCall;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Where the loop writes what happened, as it happens: the step trace ({@code agent_step}) and the
 * messages of the turn. Writing each piece when it exists, rather than at the end, keeps a trace of
 * runs that are cancelled or fail half-way.
 */
public interface RunJournal {

    /** One model call or tool call; payloads are already truncated. */
    void step(StepKind kind, String name, JsonNode input, JsonNode output, long latencyMs, String error);

    /** An assistant message (text, tool calls, or both); returns its ID. */
    UUID assistant(String content, List<ToolCall> calls);

    /** The answer to one tool call: {@code modelContent} is exactly what the model saw. */
    void tool(ToolOutcome outcome, String modelContent);
}
