package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.TailoringApi;
import com.jobradar.agent.application.tool.Args;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ToolRisk;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Scores every base CV of the user against one posting (tailoring {@code GET /ats/{postingId}}). */
final class CompareBaseCvsTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["postingId"],
             "properties": {"postingId": {"type": "string", "format": "uuid"}}}
            """);

    private final TailoringApi tailoring;

    CompareBaseCvsTool(TailoringApi tailoring) {
        this.tailoring = tailoring;
    }

    @Override
    public String name() {
        return "compare_base_cvs";
    }

    @Override
    public String description() {
        return "Compare the user's base CVs for one posting: an ATS keyword score per base CV and the keywords "
                + "each one misses. Use it to pick a base CV before tailor_cv.";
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
        JsonNode response = tailoring.compareBaseCvs(postingId);
        List<JsonNode> results = new ArrayList<>();
        response.path("results").forEach(results::add);
        results.sort(Comparator.comparingDouble((JsonNode r) -> r.path("score").asDouble()).reversed());
        ArrayNode sorted = Json.array();
        results.forEach(r -> sorted.add(Json.pick(r, "baseCvId", "name", "score", "matchedKeywords", "missingKeywords")));
        ObjectNode data = Json.object();
        data.put("postingId", postingId.toString());
        data.set("results", sorted);
        if (!results.isEmpty()) {
            data.set("best", sorted.get(0));
            return ToolResult.ok("best: " + Json.text(results.getFirst(), "name") + " (ATS "
                    + Math.round(results.getFirst().path("score").asDouble()) + ")", data);
        }
        return ToolResult.ok("no base CVs to compare", data);
    }
}
