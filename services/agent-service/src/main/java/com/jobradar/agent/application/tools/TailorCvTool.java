package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.TailoringApi;
import com.jobradar.agent.application.tool.Args;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ToolRisk;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates a CV version tailored to a posting (tailoring {@code POST /cv-versions}). Tailoring selects
 * and orders the user's existing bullets; it never writes new CV text, so this is reversible (the
 * version can simply be ignored or deleted) and cannot invent content.
 */
final class TailorCvTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["postingId"],
             "properties": {
               "postingId": {"type": "string", "format": "uuid"},
               "baseCvId": {"type": "string", "format": "uuid",
                            "description": "Base CV to start from; omit to use the posting's track default"}}}
            """);

    private final TailoringApi tailoring;

    TailorCvTool(TailoringApi tailoring) {
        this.tailoring = tailoring;
    }

    @Override
    public String name() {
        return "tailor_cv";
    }

    @Override
    public String description() {
        return "Create a CV version tailored to one posting from the user's existing bullets, with its ATS score. "
                + "Returns the cvVersionId to pass to propose_application.";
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
        UUID baseCvId = Args.optionalUuid(arguments, "baseCvId").orElse(null);
        JsonNode version = tailoring.createCvVersion(postingId, baseCvId);
        ObjectNode data = Json.pick(version, "id", "postingId", "baseCvId", "atsScore", "status", "bulletIds");
        data.put("postingId", Json.text(version, "postingId") == null ? postingId.toString() : Json.text(version, "postingId"));
        data.put("cvVersionId", Json.text(version, "id"));
        String ats = version.hasNonNull("atsScore") ? "ATS " + Math.round(version.get("atsScore").asDouble()) : "ATS pending";
        return ToolResult.ok("tailored CV, " + ats, data);
    }
}
