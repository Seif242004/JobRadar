package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.ToolRisk;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * A tool whose answer holds lines of the user's CV, which the model may read only once the user has
 * agreed to it. Until then the model is told so, and what the user can do about it, instead.
 */
record AskFirst(Tool tool, ProfileApi profile) implements Tool {

    static final String ERROR = "cv_not_shared";

    static boolean agreed(ProfileApi profile) {
        return agreed(profile.me());
    }

    /** Missing means no: nobody is taken to have agreed. */
    static boolean agreed(JsonNode me) {
        return me.path("preferences").path("aiConsent").asBoolean(false);
    }

    @Override
    public ToolResult execute(JsonNode arguments, ToolContext context) {
        if (!agreed(profile)) {
            return ToolResult.error(ERROR, "The user has not agreed that the AI may read their CV. Do not guess what it "
                    + "says. Tell them they can turn on \"Let the AI read my CV\" under Settings, Privacy, and help "
                    + "with what you can without it.");
        }
        return tool.execute(arguments, context);
    }

    @Override
    public String name() {
        return tool.name();
    }

    @Override
    public String description() {
        return tool.description();
    }

    @Override
    public JsonNode parameters() {
        return tool.parameters();
    }

    @Override
    public ToolRisk risk() {
        return tool.risk();
    }

    @Override
    public Set<ConversationMode> modes() {
        return tool.modes();
    }
}
