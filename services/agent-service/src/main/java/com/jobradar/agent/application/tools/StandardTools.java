package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.ApplicationApi;
import com.jobradar.agent.application.port.IngestionApi;
import com.jobradar.agent.application.port.MatchingApi;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.port.TailoringApi;
import com.jobradar.agent.application.prompt.TaskPrompter;
import com.jobradar.agent.application.tool.Tool;
import java.util.List;
import java.util.Set;

/**
 * The agent's complete tool set, in one place: the Spring configuration and the eval runner both build it
 * here, so the evals exercise exactly the tools production offers. Notice what is not in the list: there
 * is no tool that approves or sends an application, sends an email, confirms a bullet or accepts a
 * suggestion. Tools that show the model lines of the CV ask first ({@link AskFirst}).
 */
public final class StandardTools {

    /** The tools whose results hold lines of the user's CV. */
    public static final Set<String> SHOW_THE_CV = Set.of("get_profile", "explain_match", "draft_application_email",
            "interview_prep", "suggest_bullet_improvements");

    private StandardTools() {}

    public static List<Tool> create(MatchingApi matching, IngestionApi ingestion, ProfileApi profile,
            TailoringApi tailoring, ApplicationApi applications, TaskPrompter prompter) {
        return List.of(
                new SearchPostingsTool(matching),
                new ListMatchesTool(matching),
                new ExplainMatchTool(matching, ingestion, profile),
                new AskFirst(new GetProfileTool(profile), profile),
                new CompareBaseCvsTool(tailoring),
                new TailorCvTool(tailoring),
                new AskFirst(new DraftApplicationEmailTool(profile, ingestion, prompter), profile),
                new ProposeApplicationTool(applications),
                new ApplicationStatsTool(applications),
                new AskFirst(new InterviewPrepTool(profile, ingestion, prompter), profile),
                new RecordFeedbackTool(matching),
                new DraftBulletsTool(profile),
                new AskFirst(new SuggestBulletImprovementsTool(profile), profile));
    }
}
