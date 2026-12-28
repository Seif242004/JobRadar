package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.DownstreamException;
import com.jobradar.agent.application.port.IngestionApi;
import com.jobradar.agent.application.port.MatchingApi;
import com.jobradar.agent.application.port.ProfileApi;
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
 * Why a posting scored what it did: matching's explanation (signals, weights, best bullets, reason,
 * eligibility) plus the posting itself from ingestion, so the model can point at actual requirements.
 */
final class ExplainMatchTool implements Tool {

    static final int DESCRIPTION_CHARS = 1800;

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["postingId"],
             "properties": {"postingId": {"type": "string", "format": "uuid"}}}
            """);

    private final MatchingApi matching;
    private final IngestionApi ingestion;
    private final ProfileApi profile;

    ExplainMatchTool(MatchingApi matching, IngestionApi ingestion, ProfileApi profile) {
        this.matching = matching;
        this.ingestion = ingestion;
        this.profile = profile;
    }

    @Override
    public String name() {
        return "explain_match";
    }

    @Override
    public String description() {
        return "Explain why one posting got its fit score for this user: the score blend, each signal, the user's "
                + "best matching bullets, eligibility, and the posting's own description.";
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
        UUID postingId = Args.uuid(arguments, "postingId");
        JsonNode match = matching.match(postingId);
        ObjectNode data = Json.pick(match, "postingId", "title", "companyName", "location", "remotePolicy", "level",
                "jobType", "band", "fitScore", "eligible", "ineligibleReason", "ageMinutes", "deadline", "closed");
        data.put("postingId", postingId.toString());
        JsonNode explanation = match.path("explanation");
        if (explanation.isObject()) {
            data.setAll(Json.pick(explanation, "reason", "signals", "weights", "bestBullets", "eligibility", "trust",
                    "degraded"));
            // The score explains itself without the CV's own lines when the user keeps those from the AI.
            if (data.has("bestBullets") && !AskFirst.agreed(profile)) {
                data.remove("bestBullets");
            }
        }
        try {
            JsonNode posting = ingestion.posting(postingId);
            ObjectNode details = Json.pick(posting, "applyChannel", "postedAt", "deadline", "closedAt");
            details.put("description", Json.cut(Json.text(posting, "description"), DESCRIPTION_CHARS));
            data.set("posting", details);
        } catch (DownstreamException e) {
            // The score explanation stands on its own; the description only adds context.
            data.put("postingUnavailable", e.getMessage());
        }
        String score = data.hasNonNull("fitScore") ? "fit " + Math.round(data.get("fitScore").asDouble()) : "no score";
        return ToolResult.ok(score + " · " + Json.text(data, "title"), data);
    }
}
