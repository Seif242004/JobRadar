package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.ApplicationApi;
import com.jobradar.agent.application.port.IngestionApi;
import com.jobradar.agent.application.port.MatchingApi;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.port.TailoringApi;
import com.jobradar.agent.application.prompt.TaskPrompter;
import com.jobradar.agent.application.tool.Tool;
import java.util.List;

/**
 * The agent's complete tool set, in one place: the Spring configuration and the eval runner both build it
 * here, so the evals exercise exactly the tools production offers. Notice what is not in the list: there
 * is no tool that approves or sends an application, sends an email, confirms a bullet or accepts a
 * suggestion.
 */
public final class StandardTools {

    private StandardTools() {}

    public static List<Tool> create(MatchingApi matching, IngestionApi ingestion, ProfileApi profile,
            TailoringApi tailoring, ApplicationApi applications, TaskPrompter prompter) {
        return List.of(
                new SearchPostingsTool(matching),
                new ListMatchesTool(matching),
                new ExplainMatchTool(matching, ingestion),
                new GetProfileTool(profile),
                new CompareBaseCvsTool(tailoring),
                new TailorCvTool(tailoring),
                new DraftApplicationEmailTool(profile, ingestion, prompter),
                new ProposeApplicationTool(applications),
                new ApplicationStatsTool(applications),
                new InterviewPrepTool(profile, ingestion, prompter),
                new RecordFeedbackTool(matching),
                new DraftBulletsTool(profile),
                new SuggestBulletImprovementsTool(profile));
    }
}
