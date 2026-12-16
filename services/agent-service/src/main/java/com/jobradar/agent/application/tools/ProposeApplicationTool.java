package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.ApplicationApi;
import com.jobradar.agent.application.tool.Args;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ToolRisk;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Puts an application in the user's review queue as PROPOSED (application {@code POST /applications}).
 * This is as far as the agent can go: approval and sending happen only when the user presses approve in
 * the web app, and {@link ApplicationApi} has no method that could do either.
 */
final class ProposeApplicationTool implements Tool {

    static final String REVIEW_PATH = "/applications?tab=queue";

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["postingId"],
             "properties": {
               "postingId": {"type": "string", "format": "uuid"},
               "cvVersionId": {"type": "string", "format": "uuid", "description": "From tailor_cv, when there is one"},
               "channel": {"type": "string", "enum": ["EMAIL", "WEB", "GOOGLE_FORM", "ATS"]},
               "coverNote": {"type": "string", "maxLength": 1500,
                             "description": "Short note for the user's review, built only from tool results"}}}
            """);

    private final ApplicationApi applications;

    ProposeApplicationTool(ApplicationApi applications) {
        this.applications = applications;
    }

    @Override
    public String name() {
        return "propose_application";
    }

    @Override
    public String description() {
        return "Propose an application for one posting. It is NOT sent: it lands in the user's review queue as "
                + "PROPOSED and only the user can approve it there. Tell the user to review it in their queue.";
    }

    @Override
    public JsonNode parameters() {
        return SCHEMA;
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.PROPOSE;
    }

    @Override
    public ToolResult execute(JsonNode arguments, ToolContext context) {
        ObjectNode body = Json.object();
        body.put("postingId", Args.string(arguments, "postingId"));
        Args.optionalString(arguments, "cvVersionId").ifPresent(v -> body.put("cvVersionId", v));
        Args.optionalString(arguments, "channel").ifPresent(v -> body.put("channel", v));
        Args.optionalString(arguments, "coverNote").ifPresent(v -> body.put("coverNote", v));
        JsonNode application = applications.propose(body);
        ObjectNode data = Json.object();
        data.put("applicationId", Json.text(application, "id"));
        data.put("postingId", body.get("postingId").asString());
        data.put("status", application.hasNonNull("status") ? application.get("status").asString() : "PROPOSED");
        String title = Json.text(application, "postingTitle");
        String company = Json.text(application, "companyName");
        if (title != null) {
            data.put("postingTitle", company == null ? title : title + " at " + company);
        }
        data.put("reviewPath", REVIEW_PATH);
        data.put("note", "Proposed only. Nothing was sent: the user reviews and approves it in their queue.");
        return ToolResult.ok("proposed for your review", data);
    }
}
