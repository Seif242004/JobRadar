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
 * Saves CV bullets written from what the user said in the conversation as DRAFTs (profile
 * {@code POST /internal/profiles/{userId}/bullets/drafts}). Drafts never reach a CV until the user
 * confirms each one in the CV studio; profile-service derives skills and metrics from the text when the
 * model leaves them out.
 */
final class DraftBulletsTool implements Tool {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["bullets"],
             "properties": {
               "bullets": {"type": "array", "minItems": 1, "maxItems": 12,
                 "items": {"type": "object", "additionalProperties": false, "required": ["section", "text"],
                   "properties": {
                     "section": {"type": "string", "enum": ["EXPERIENCE", "PROJECT", "EDUCATION", "SKILL", "AWARD", "OTHER"]},
                     "group": {"type": "string", "maxLength": 200,
                               "description": "What the bullet belongs to, e.g. 'Acme — Backend Intern' or a project name"},
                     "text": {"type": "string", "minLength": 10, "maxLength": 300,
                              "description": "One concise line, starting with a verb, using only facts the user stated"},
                     "skills": {"type": "array", "maxItems": 15, "items": {"type": "string", "minLength": 1, "maxLength": 60}},
                     "metrics": {"type": "array", "maxItems": 10, "items": {"type": "string", "minLength": 1, "maxLength": 30}}}}}}}
            """);

    private final ProfileApi profile;

    DraftBulletsTool(ProfileApi profile) {
        this.profile = profile;
    }

    @Override
    public String name() {
        return "draft_bullets";
    }

    @Override
    public String description() {
        return "Save CV bullets you wrote from the user's own answers as drafts. The user confirms, edits or rejects "
                + "each draft in the CV studio. Use only facts, skills and numbers the user actually said.";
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
        if (Json.hasHiddenContact(arguments.path("bullets"), "text")) {
            return ToolResult.error("contact-hidden", Json.HIDDEN_CONTACT);
        }
        ObjectNode body = Json.object();
        ArrayNode bullets = body.putArray("bullets");
        for (JsonNode b : arguments.path("bullets")) {
            ObjectNode draft = Json.pick(b, "section", "group", "text", "skills", "metrics");
            draft.put("text", draft.get("text").asString().strip());
            bullets.add(draft);
        }
        // The user is the verified caller; the model cannot choose whose profile receives drafts.
        JsonNode created = profile.addBulletDrafts(context.userId(), body);
        ArrayNode items = Json.array();
        for (JsonNode d : Json.items(created)) {
            items.add(Json.pick(d, "id", "section", "group", "text", "skills", "metrics", "status"));
        }
        ObjectNode data = Json.object();
        data.put("count", items.size());
        data.set("items", items);
        data.put("note", "Drafts only: the user confirms each one in the CV studio.");
        return ToolResult.ok(items.size() + " draft bullets", data);
    }
}
