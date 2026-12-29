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
 * The user's profile as the agent needs it: headline, education, preferences, bullets with their IDs,
 * base CVs and tracks. The name and contact details (email, phone) are left out: no tool needs them, so the
 * model never holds them.
 */
final class GetProfileTool implements Tool {

    static final int MAX_BULLETS = 80;

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "properties": {}}
            """);

    private final ProfileApi profile;

    GetProfileTool(ProfileApi profile) {
        this.profile = profile;
    }

    @Override
    public String name() {
        return "get_profile";
    }

    @Override
    public String description() {
        return "Read the user's profile: headline, education, job preferences, CV bullets (with IDs and status), "
                + "base CVs and tracks.";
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
    public Set<ConversationMode> modes() {
        return Set.of(ConversationMode.GENERAL, ConversationMode.CV_BUILDER);
    }

    @Override
    public ToolResult execute(JsonNode arguments, ToolContext context) {
        JsonNode me = profile.me();
        return ToolResult.ok(summary(me), view(me));
    }

    static ObjectNode view(JsonNode me) {
        ObjectNode data = Json.object();
        data.set("header", Json.pick(me.path("header"), "headline", "location", "education", "languages"));
        data.set("preferences", me.path("preferences"));
        ArrayNode bullets = Json.array();
        for (JsonNode b : Json.items(me.path("bullets"))) {
            if (bullets.size() >= MAX_BULLETS) {
                break;
            }
            bullets.add(Json.pick(b, "id", "section", "group", "text", "skills", "metrics", "status"));
        }
        data.set("bullets", bullets);
        ArrayNode baseCvs = Json.array();
        for (JsonNode cv : Json.items(me.path("baseCvs"))) {
            ObjectNode v = Json.pick(cv, "id", "name", "trackId");
            v.put("bulletCount", cv.path("bulletIds").size());
            baseCvs.add(v);
        }
        data.set("baseCvs", baseCvs);
        ArrayNode tracks = Json.array();
        for (JsonNode t : Json.items(me.path("tracks"))) {
            tracks.add(Json.pick(t, "id", "name", "roles", "baseCvId"));
        }
        data.set("tracks", tracks);
        return data;
    }

    private static String summary(JsonNode me) {
        return me.path("bullets").size() + " bullets, " + me.path("baseCvs").size() + " base CVs";
    }
}
