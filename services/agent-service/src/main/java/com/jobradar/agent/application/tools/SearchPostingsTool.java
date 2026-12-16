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

/** Semantic search over open postings (matching {@code GET /search/semantic}). */
final class SearchPostingsTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["query"],
             "properties": {
               "query": {"type": "string", "minLength": 2, "maxLength": 300,
                         "description": "What to look for, in words: role, stack, city, seniority"},
               "limit": {"type": "integer", "minimum": 1, "maximum": 20, "description": "Default 8"}}}
            """);

    private final MatchingApi matching;

    SearchPostingsTool(MatchingApi matching) {
        this.matching = matching;
    }

    @Override
    public String name() {
        return "search_postings";
    }

    @Override
    public String description() {
        return "Search open job postings by meaning (for example 'junior Java backend Cairo'). Returns postings with "
                + "a similarity score. Use list_matches instead for the user's scored matches by band.";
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
        String query = Args.string(arguments, "query");
        JsonNode response = matching.search(query, Args.integer(arguments, "limit", 8));
        ArrayNode items = Json.array();
        for (JsonNode hit : Json.items(response)) {
            items.add(Json.pick(hit, "postingId", "title", "companyName", "similarity"));
        }
        ObjectNode data = Json.object();
        data.put("query", query);
        data.set("items", items);
        return ToolResult.ok(items.size() + (items.size() == 1 ? " result" : " results"), data);
    }
}
