package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.MatchingApi;
import com.jobradar.agent.application.tool.Args;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ToolRisk;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Records what the user said about a posting, which trains their ranker (matching feedback). */
final class RecordFeedbackTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["postingId", "kind"],
             "properties": {
               "postingId": {"type": "string", "format": "uuid"},
               "kind": {"type": "string", "enum": ["SAVED", "SKIPPED", "HIDDEN", "APPLIED"]}}}
            """);

    private final MatchingApi matching;

    RecordFeedbackTool(MatchingApi matching) {
        this.matching = matching;
    }

    @Override
    public String name() {
        return "record_feedback";
    }

    @Override
    public String description() {
        return "Record the user's own verdict on a posting (SAVED, SKIPPED, HIDDEN, or APPLIED when they applied "
                + "themselves) to improve their ranking. Only when the user says so; never guess.";
    }

    @Override
    public JsonNode parameters() {
        return SCHEMA;
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.REVERSIBLE;
    }

    @Override
    public ToolResult execute(JsonNode arguments, ToolContext context) {
        UUID postingId = Args.uuid(arguments, "postingId");
        String kind = Args.string(arguments, "kind");
        JsonNode receipt = matching.recordFeedback(postingId, kind);
        ObjectNode data = Json.pick(receipt, "id", "createdAt");
        data.put("postingId", postingId.toString());
        data.put("kind", kind);
        return ToolResult.ok("recorded " + kind.toLowerCase(java.util.Locale.ROOT), data);
    }
}
