package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.ApplicationApi;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ToolRisk;
import tools.jackson.databind.JsonNode;

/** The user's application funnel (application {@code GET /applications/stats}). */
final class ApplicationStatsTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "properties": {}}
            """);

    private final ApplicationApi applications;

    ApplicationStatsTool(ApplicationApi applications) {
        this.applications = applications;
    }

    @Override
    public String name() {
        return "application_stats";
    }

    @Override
    public String description() {
        return "Read the user's application statistics: daily cap and approvals today, applications per status, "
                + "weekly applications and responses, response rate.";
    }

    @Override
    public JsonNode parameters() {
        return SCHEMA;
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.READ;
    }

    @Override
    public ToolResult execute(JsonNode arguments, ToolContext context) {
        JsonNode stats = applications.stats();
        String summary = stats.has("approvedToday") && stats.has("dailyCap")
                ? stats.get("approvedToday").asInt() + " of " + stats.get("dailyCap").asInt() + " approved today"
                : "application statistics";
        return ToolResult.ok(summary, stats);
    }
}
