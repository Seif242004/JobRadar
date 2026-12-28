package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.tailoring.application.CvPlanner.CvInput;
import com.jobradar.tailoring.application.CvPlanner.Entry;
import com.jobradar.tailoring.application.CvPlanner.JobInput;
import com.jobradar.tailoring.application.CvPlanner.SkillLine;
import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.ChatGateway.Reply;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CvPlannerTest {

    private final ChatGateway chat = mock(ChatGateway.class);
    private final SkillDictionary skills = SkillDictionary.of("Java", "Spring Boot | spring", "PostgreSQL | postgres",
            "Kubernetes | k8s", "React", "Python");
    private final CvPlanner planner = new CvPlanner(chat, skills, JsonMapper.builder().build(), 1200, 6000);
    private final UUID user = UUID.randomUUID();

    // An invented sample CV.
    private final CvInput cv = new CvInput(
            "Computer engineering student who builds web apps and APIs.",
            List.of(new SkillLine("Languages", List.of("Python", "Java", "TypeScript")),
                    new SkillLine("Frameworks", List.of("React", "Spring Boot"))),
            List.of(new Entry("job-1", "Intern, Nile Labs", List.of(
                            "Built React dashboards for 3 teams.", "Wrote a Spring Boot API on PostgreSQL.")),
                    new Entry("proj-1", "Course project", List.of("Trained a CNN in Python."))));
    private final JobInput job = new JobInput("Backend Engineer", "Acme", "Java, Spring Boot and PostgreSQL. Kubernetes a plus.");

    private void answer(String json) {
        when(chat.complete(any())).thenReturn(new Reply(json, "nvidia/nemotron", "nvidia"));
    }

    @Test
    void referencesBecomeTheNewOrderAndNothingIsDroppedOrAdded() {
        answer("""
                {"skillLines": [{"line": "s2", "items": ["s2-2"]}, {"line": "s1", "items": ["s1-2", "s1-1"]}],
                 "bulletOrder": [{"entry": "e1", "bullets": ["e1-2"]}],
                 "summary": "Computer engineering student who builds Spring Boot APIs."}""");

        var plan = planner.plan(user, cv, job);

        assertThat(plan.skills()).containsExactly(
                new SkillLine("Frameworks", List.of("Spring Boot", "React")),
                new SkillLine("Languages", List.of("Java", "Python", "TypeScript")));
        assertThat(plan.entries()).extracting(CvPlanner.EntryOrder::order)
                .containsExactly(List.of(1, 0), List.of(0));
        assertThat(plan.summary()).contains("Spring Boot");
        assertThat(plan.notes()).isEmpty();
        assertThat(plan.model()).isEqualTo("nvidia/nemotron");
    }

    @Test
    void referencesToOtherLinesOrUnknownItemsAreIgnored() {
        answer("""
                {"skillLines": [{"line": "s1", "items": ["s2-1", "s1-9", "s1-3"]}, {"line": "s7", "items": []}],
                 "bulletOrder": [{"entry": "e2", "bullets": ["e1-1"]}], "summary": null}""");

        var plan = planner.plan(user, cv, job);

        assertThat(plan.skills().getFirst().items()).containsExactly("TypeScript", "Python", "Java");
        assertThat(plan.skills().get(1).items()).containsExactly("React", "Spring Boot");
        assertThat(plan.entries().get(1).order()).containsExactly(0);
        assertThat(plan.summary()).isNull();
    }

    @Test
    void aSummaryNamingASkillTheCvLacksIsDropped() {
        answer("""
                {"skillLines": [], "bulletOrder": [], "summary": "Engineering student with Java and Kubernetes."}""");

        var plan = planner.plan(user, cv, job);

        assertThat(plan.summary()).isNull();
        assertThat(plan.notes()).containsExactly("summary-rejected");
    }

    @Test
    void aSummaryWithANewNumberOrMuchLongerIsDropped() {
        assertThat(planner.summaryProblem("Student who built APIs for 12 teams.", cv, job)).isPresent();
        assertThat(planner.summaryProblem("Student who built dashboards for 3 teams.", cv, job)).isEmpty();
        assertThat(planner.summaryProblem("x".repeat(200), cv, job)).isPresent();
    }

    @Test
    void theRoleAndCompanyFromThePostingMayBeNamed() {
        assertThat(planner.summaryProblem("Engineering student aiming at the Backend Engineer role at Acme.", cv, job))
                .isEmpty();
    }

    @Test
    void noPlanComesWithTheRealReason() {
        when(chat.complete(any())).thenReturn(new Reply("{}", "echo", "mock"));
        gives(AiUnavailable.NOT_SET_UP, () -> planner.plan(user, cv, job));

        fails(DownstreamException.NOT_SET_UP);
        gives(AiUnavailable.NOT_SET_UP, () -> planner.plan(user, cv, job));
        fails(DownstreamException.UNAVAILABLE);
        gives(AiUnavailable.BUSY, () -> planner.plan(user, cv, job));
        fails(DownstreamException.ERROR);
        gives(AiUnavailable.BUSY, () -> planner.plan(user, cv, job));
        fails(DownstreamException.BUDGET_EXHAUSTED);
        gives(AiUnavailable.LIMIT, () -> planner.plan(user, cv, job));
    }

    private void fails(String reason) {
        org.mockito.Mockito.doThrow(new DownstreamException("llm-gateway", reason, "no answer")).when(chat).complete(any());
    }

    @Test
    void aFullPageGetsRoomForEveryReference() {
        assertThat(planner.tokensFor(cv)).isEqualTo(1200);
        List<String> skillsOfALine = java.util.stream.IntStream.range(0, 15).mapToObj(i -> "Skill " + i).toList();
        List<String> lines = List.of("a", "b", "c");
        CvInput full = new CvInput("x".repeat(300),
                java.util.stream.IntStream.range(0, 5).mapToObj(i -> new SkillLine("L" + i, skillsOfALine)).toList(),
                java.util.stream.IntStream.range(0, 7).mapToObj(i -> new Entry("e" + i, "Job", lines)).toList());
        // 96 references of about ten tokens each, their keys and the summary.
        assertThat(planner.tokensFor(full)).isBetween(1_800, 4_000);
    }

    private static void gives(String reason, org.assertj.core.api.ThrowableAssert.ThrowingCallable ask) {
        assertThatThrownBy(ask).isInstanceOfSatisfying(AiUnavailable.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    @Test
    void anInvalidReplyIsRetriedOnceThenGivesUp() {
        answer("not json");

        gives(AiUnavailable.NO_USE, () -> planner.plan(user, cv, job));
        verify(chat, times(2)).complete(any());
    }

    @Test
    void thePromptListsReferencesAndThePosting() {
        String prompt = planner.prompt(cv, job);

        assertThat(prompt).contains("Backend Engineer at Acme")
                .contains("[s1] Languages: [s1-1] Python [s1-2] Java [s1-3] TypeScript")
                .contains("[e1] Intern, Nile Labs")
                .contains("  [e1-2] Wrote a Spring Boot API on PostgreSQL.");
    }
}
