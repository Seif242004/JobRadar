package com.jobradar.agent.application.tool;

import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.ToolRisk;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * A capability the model may use. Each tool is a small class: a name and description the model reads, a
 * JSON Schema its arguments are validated against before {@link #execute} runs, and a risk level.
 * Tools act only for {@link ToolContext#userId()}, taken from the verified token, never from arguments.
 */
public interface Tool {

    /** Snake case, unique; what the model calls. */
    String name();

    /** What the tool does and when to use it, written for the model. */
    String description();

    /** JSON Schema of the arguments (the subset {@link JsonSchemaValidator} understands). */
    JsonNode parameters();

    ToolRisk risk();

    /** Conversation modes that offer this tool. */
    default Set<ConversationMode> modes() {
        return Set.of(ConversationMode.GENERAL);
    }

    /**
     * Runs the tool with arguments that already passed schema validation. Throwing
     * {@link com.jobradar.agent.application.port.DownstreamException} is fine: the executor turns it into a
     * failed result for the model.
     */
    ToolResult execute(JsonNode arguments, ToolContext context);
}
