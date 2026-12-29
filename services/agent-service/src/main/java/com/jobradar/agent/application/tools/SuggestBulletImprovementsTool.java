package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.ToolRisk;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Proposes rewrites of existing bullets (profile {@code POST /internal/profiles/{userId}/suggestions}).
 * profile-service runs its no-invention check on each one and flags a new skill or a new number; the
 * user accepts or rejects every suggestion, and must acknowledge flags to accept a flagged one.
 */
final class SuggestBulletImprovementsTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["items"],
             "properties": {
               "items": {"type": "array", "minItems": 1, "maxItems": 10,
                 "items": {"type": "object", "additionalProperties": false, "required": ["bulletId", "proposedText"],
                   "properties": {
                     "bulletId": {"type": "string", "format": "uuid", "description": "An existing bullet from get_profile"},
                     "proposedText": {"type": "string", "minLength": 10, "maxLength": 300},
                     "rationale": {"type": "string", "maxLength": 300}}}}}}
            """);

    private final ProfileApi profile;

    SuggestBulletImprovementsTool(ProfileApi profile) {
        this.profile = profile;
    }

    @Override
    public String name() {
        return "suggest_bullet_improvements";
    }

    @Override
    public String description() {
        return "Suggest clearer wording for existing bullets (IDs from get_profile). Keep the facts; do not add skills "
                + "or numbers. Each suggestion is checked and flagged (NEW_SKILL, NEW_NUMBER), and the user accepts or "
                + "rejects it.";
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
    public Set<ConversationMode> modes() {
        return Set.of(ConversationMode.GENERAL, ConversationMode.CV_BUILDER);
    }

    @Override
    public ToolResult execute(JsonNode arguments, ToolContext context) {
        if (Json.hasHiddenContact(arguments.path("items"), "proposedText")) {
            return ToolResult.error("contact-hidden", Json.HIDDEN_CONTACT);
        }
        ObjectNode body = Json.object();
        ArrayNode items = body.putArray("items");
        arguments.path("items").forEach(i -> items.add(Json.pick(i, "bulletId", "proposedText", "rationale")));
        body.put("createdBy", "AGENT");
        JsonNode created = profile.suggest(context.userId(), body);
        ArrayNode suggestions = Json.array();
        int flagged = 0;
        for (JsonNode s : Json.items(created)) {
            suggestions.add(Json.pick(s, "id", "bulletId", "originalText", "proposedText", "flags", "flagDetails", "status"));
            if (s.path("flags").size() > 0) {
                flagged++;
            }
        }
        ObjectNode data = Json.object();
        data.put("count", suggestions.size());
        data.put("flagged", flagged);
        data.set("items", suggestions);
        data.put("note", "Suggestions only: the user accepts or rejects each one.");
        return ToolResult.ok(suggestions.size() + " suggestions" + (flagged > 0 ? ", " + flagged + " flagged" : ""), data);
    }
}
