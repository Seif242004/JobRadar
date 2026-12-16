package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.MatchingApi;
import com.jobradar.agent.application.tool.Args;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ToolRisk;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** The user's scored matches, by priority (matching {@code GET /matches}). */
final class ListMatchesTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false,
             "properties": {
               "band": {"type": "string", "enum": ["HOT", "WARM", "BACKLOG", "DEADLINE"],
                        "description": "HOT: fresh and a strong fit; DEADLINE: closing soon. Omit for all bands"},
               "limit": {"type": "integer", "minimum": 1, "maximum": 20, "description": "Default 8"}}}
            """);

    private final MatchingApi matching;

    ListMatchesTool(MatchingApi matching) {
        this.matching = matching;
    }

    @Override
    public String name() {
        return "list_matches";
    }

    @Override
    public String description() {
        return "List the user's matched postings by priority, optionally only one band. Each has a fit score "
                + "(0 to 100), the reason it fits, its age and its deadline.";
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
        String band = Args.optionalString(arguments, "band").orElse(null);
        JsonNode response = matching.listMatches(band, Args.integer(arguments, "limit", 8));
        ArrayNode items = Json.array();
        for (JsonNode match : Json.items(response)) {
            items.add(Json.pick(match, "postingId", "title", "companyName", "location", "remotePolicy", "band",
                    "fitScore", "reason", "ageMinutes", "deadline"));
        }
        ObjectNode data = Json.object();
        if (band != null) {
            data.put("band", band);
        }
        data.set("items", items);
        String what = band == null ? "matches" : band + " matches";
        return ToolResult.ok(items.size() + " " + what, data);
    }
}
