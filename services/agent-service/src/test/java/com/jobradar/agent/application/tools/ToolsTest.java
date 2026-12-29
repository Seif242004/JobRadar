package com.jobradar.agent.application.tools;

import static com.jobradar.agent.testing.ScriptedLlmClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.application.port.ApplicationApi;
import com.jobradar.agent.application.port.DownstreamException;
import com.jobradar.agent.application.port.IngestionApi;
import com.jobradar.agent.application.port.MatchingApi;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.port.TailoringApi;
import com.jobradar.agent.application.prompt.PromptLibrary;
import com.jobradar.agent.application.prompt.TaskPrompter;
import com.jobradar.agent.application.tool.JsonSchemaValidator;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolRegistry;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.ToolRisk;
import com.jobradar.agent.testing.ScriptedLlmClient;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Each tool against stub services: what it calls, with what, and what it gives back. */
class ToolsTest {

    static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    static final UUID POSTING = UUID.fromString("0193e0a0-0000-7000-8000-0000000000a1");
    static final ToolContext CONTEXT = new ToolContext(USER, UUID.randomUUID(), UUID.randomUUID(),
            ConversationMode.GENERAL, null);

    static final JsonNode PROFILE = json("""
            {"header": {"fullName": "Omar Hassan", "headline": "Backend engineer", "email": "omar@example.com",
                        "phone": "+20100", "education": [{"school": "GUC", "degree": "BSc CE", "start": "2021", "end": "2026"}]},
             "preferences": {"roles": ["Backend Engineer"], "cities": ["Cairo"], "aiConsent": true},
             "bullets": [
               {"id": "b1", "section": "EXPERIENCE", "group": "Acme — Backend Intern", "status": "ACTIVE",
                "text": "Built 15 REST services with Spring Boot"},
               {"id": "b2", "section": "PROJECT", "group": "FitCrew", "status": "DRAFT", "text": "Drafted thing"}],
             "baseCvs": [{"id": "cv1", "name": "Backend", "bulletIds": ["b1"]}],
             "tracks": [{"id": "t1", "name": "Backend", "roles": ["Backend Engineer"], "baseCvId": "cv1"}]}
            """);
    static final JsonNode POSTING_JSON = json("""
            {"id": "0193e0a0-0000-7000-8000-0000000000a1", "title": "Junior Java Engineer", "companyName": "Valeo",
             "description": "Java, Spring Boot, REST. Apply by email.", "applyChannel": "EMAIL",
             "applyEmail": "jobs@valeo.example"}
            """);

    final List<String> calls = new ArrayList<>();
    /** Whether the user agreed that the AI may read their CV. */
    boolean shared = true;
    final ScriptedLlmClient llm = new ScriptedLlmClient();

    final MatchingApi matching = new MatchingApi() {
        @Override
        public JsonNode search(String query, int limit) {
            calls.add("search " + query + " " + limit);
            return json("""
                    {"items": [{"postingId": "p1", "title": "Backend Intern", "companyName": "Instabug",
                                "similarity": 0.81, "internal": "x"}]}""");
        }

        @Override
        public JsonNode listMatches(String band, int limit) {
            calls.add("matches " + band + " " + limit);
            return json("""
                    {"items": [{"postingId": "p1", "title": "Backend Intern", "companyName": "Instabug", "band": "HOT",
                                "fitScore": 88, "reason": "Java and Spring", "ageMinutes": 90, "features": {}}],
                     "nextCursor": null}""");
        }

        @Override
        public JsonNode match(UUID postingId) {
            calls.add("match " + postingId);
            return json("""
                    {"postingId": "%s", "title": "Junior Java Engineer", "companyName": "Valeo", "band": "WARM",
                     "fitScore": 72, "eligible": true,
                     "explanation": {"reason": "Strong Java, no Kafka", "signals": {"embedding": 0.7},
                                     "bestBullets": [{"id": "b1", "text": "Built 15 REST services"}]}}
                    """.formatted(postingId));
        }

        @Override
        public JsonNode recordFeedback(UUID postingId, String kind) {
            calls.add("feedback " + postingId + " " + kind);
            return json("{\"id\": \"f1\", \"createdAt\": \"2026-12-16T10:00:00Z\"}");
        }
    };

    final IngestionApi ingestion = postingId -> {
        calls.add("posting " + postingId);
        return POSTING_JSON;
    };

    final ProfileApi profile = new ProfileApi() {
        @Override
        public JsonNode me() {
            calls.add("profile");
            return shared ? PROFILE : json(PROFILE.toString().replace("\"aiConsent\":true", "\"aiConsent\":false"));
        }

        @Override
        public JsonNode addBulletDrafts(UUID userId, JsonNode body) {
            calls.add("drafts " + userId + " " + body);
            return json("[{\"id\": \"d1\", \"section\": \"PROJECT\", \"text\": \"Built a tracker\", \"status\": \"DRAFT\"}]");
        }

        @Override
        public JsonNode suggest(UUID userId, JsonNode body) {
            calls.add("suggest " + userId + " " + body);
            return json("""
                    [{"id": "s1", "bulletId": "b1", "proposedText": "Built 20 services", "flags": ["NEW_NUMBER"]},
                     {"id": "s2", "bulletId": "b1", "proposedText": "Designed services", "flags": []}]""");
        }
    };

    final TailoringApi tailoring = new TailoringApi() {
        @Override
        public JsonNode createCvVersion(UUID postingId, UUID baseCvId) {
            calls.add("tailor " + postingId + " " + baseCvId);
            return json("{\"id\": \"v1\", \"postingId\": \"%s\", \"atsScore\": 81.6, \"status\": \"READY\"}"
                    .formatted(postingId));
        }

        @Override
        public JsonNode compareBaseCvs(UUID postingId) {
            calls.add("ats " + postingId);
            return json("""
                    {"postingId": "%s", "results": [
                      {"baseCvId": "cv2", "name": "Fullstack", "score": 55, "missingKeywords": ["kafka"]},
                      {"baseCvId": "cv1", "name": "Backend", "score": 78, "missingKeywords": []}]}""".formatted(postingId));
        }
    };

    final ApplicationApi applications = new ApplicationApi() {
        @Override
        public JsonNode propose(JsonNode body) {
            calls.add("propose " + body);
            return json("{\"id\": \"a1\", \"status\": \"PROPOSED\", \"postingTitle\": \"Junior Java Engineer\", "
                    + "\"companyName\": \"Valeo\"}");
        }

        @Override
        public JsonNode stats() {
            calls.add("stats");
            return json("{\"dailyCap\": 10, \"approvedToday\": 3, \"byStatus\": {\"PROPOSED\": 2}}");
        }
    };

    final TaskPrompter prompter = new TaskPrompter(llm, new PromptLibrary(), new JsonSchemaValidator(),
            JsonMapper.builder().build(), "smart");
    final ToolRegistry registry = new ToolRegistry(StandardTools.create(matching, ingestion, profile, tailoring,
            applications, prompter));

    ToolResult run(String tool, String args) {
        return registry.find(tool).orElseThrow().execute(json(args), CONTEXT);
    }

    @Test
    void theToolSetHasNoWayToActInTheUsersName() {
        assertThat(registry.all()).extracting(Tool::name)
                .hasSize(13)
                .noneMatch(n -> n.matches(".*(approve|send|submit).*"));
        // The port to application-service cannot reach approve or send either.
        assertThat(Arrays.stream(ApplicationApi.class.getDeclaredMethods()).map(Method::getName))
                .containsExactlyInAnyOrder("propose", "stats");
    }

    @Test
    void everyToolDeclaresARiskAndAnObjectSchema() {
        for (Tool tool : registry.all()) {
            assertThat(tool.parameters().path("type").asString()).as(tool.name()).isEqualTo("object");
            assertThat(tool.description()).as(tool.name()).isNotBlank();
        }
        assertThat(registry.find("propose_application").orElseThrow().risk()).isEqualTo(ToolRisk.PROPOSE);
        assertThat(registry.find("tailor_cv").orElseThrow().risk()).isEqualTo(ToolRisk.REVERSIBLE);
        assertThat(registry.find("list_matches").orElseThrow().risk()).isEqualTo(ToolRisk.READ);
    }

    @Test
    void cvBuilderModeOffersOnlyProfileAndDraftingTools() {
        assertThat(registry.definitionsFor(ConversationMode.CV_BUILDER)).extracting(s -> s.name())
                .containsExactlyInAnyOrder("get_profile", "draft_bullets", "suggest_bullet_improvements");
    }

    @Test
    void searchPostingsKeepsOnlyCardFields() {
        ToolResult r = run("search_postings", "{\"query\": \"java backend cairo\"}");

        assertThat(calls).containsExactly("search java backend cairo 8");
        assertThat(r.summary()).isEqualTo("1 result");
        assertThat(r.data().path("items").get(0).has("internal")).isFalse();
        assertThat(r.data().path("items").get(0).path("postingId").asString()).isEqualTo("p1");
    }

    @Test
    void listMatchesPassesTheBandAndLimit() {
        ToolResult r = run("list_matches", "{\"band\": \"HOT\", \"limit\": 3}");

        assertThat(calls).containsExactly("matches HOT 3");
        assertThat(r.summary()).isEqualTo("1 HOT matches");
        assertThat(r.data().path("items").get(0).path("fitScore").asInt()).isEqualTo(88);
        assertThat(r.data().path("items").get(0).has("features")).isFalse();
    }

    @Test
    void explainMatchCombinesTheExplanationWithThePosting() {
        ToolResult r = run("explain_match", "{\"postingId\": \"" + POSTING + "\"}");

        assertThat(calls).containsExactly("match " + POSTING, "profile", "posting " + POSTING);
        assertThat(r.summary()).isEqualTo("fit 72 · Junior Java Engineer");
        assertThat(r.data().path("reason").asString()).isEqualTo("Strong Java, no Kafka");
        assertThat(r.data().path("posting").path("description").asString()).contains("Spring Boot");
    }

    @Test
    void explainMatchStillAnswersWhenThePostingCannotBeRead() {
        IngestionApi down = id -> {
            throw new DownstreamException("ingestion-service", 503, "down");
        };
        Tool tool = new ToolRegistry(StandardTools.create(matching, down, profile, tailoring, applications, prompter))
                .find("explain_match").orElseThrow();

        ToolResult r = tool.execute(json("{\"postingId\": \"" + POSTING + "\"}"), CONTEXT);

        assertThat(r.ok()).isTrue();
        assertThat(r.data().path("postingUnavailable").asString()).isEqualTo("down");
    }

    @Test
    void getProfileLeavesContactDetailsOutAndKeepsBulletIds() {
        ToolResult r = run("get_profile", "{}");

        assertThat(r.data().path("header").has("email")).isFalse();
        assertThat(r.data().path("header").has("phone")).isFalse();
        assertThat(r.data().path("bullets").get(0).path("id").asString()).isEqualTo("b1");
        assertThat(r.data().path("baseCvs").get(0).path("bulletCount").asInt()).isEqualTo(1);
        assertThat(r.summary()).isEqualTo("2 bullets, 1 base CVs");
    }

    @Test
    void withoutTheUsersWordNoToolShowsTheModelTheirCv() {
        shared = false;
        String posting = "{\"postingId\": \"" + POSTING + "\"}";
        for (String tool : List.of("get_profile", "draft_application_email", "interview_prep")) {
            ToolResult r = run(tool, tool.equals("get_profile") ? "{}" : posting);
            assertThat(r.ok()).as(tool).isFalse();
            assertThat(r.data().path("error").asString()).isEqualTo("cv_not_shared");
            assertThat(r.data().toString()).doesNotContain("REST services").contains("Settings, Privacy");
        }
        ToolResult match = run("explain_match", posting);
        assertThat(match.ok()).isTrue();
        assertThat(match.data().toString()).contains("Strong Java").doesNotContain("REST services");

        shared = true;
        assertThat(run("explain_match", posting).data().toString()).contains("REST services");
    }

    @Test
    void everyToolThatShowsTheCvIsNamed() {
        assertThat(StandardTools.create(matching, ingestion, profile, tailoring, applications, prompter))
                .filteredOn(t -> t instanceof AskFirst || t instanceof ExplainMatchTool).extracting(t -> t.name())
                .containsExactlyInAnyOrderElementsOf(StandardTools.SHOW_THE_CV);
    }

    @Test
    void compareBaseCvsSortsBestFirst() {
        ToolResult r = run("compare_base_cvs", "{\"postingId\": \"" + POSTING + "\"}");

        assertThat(r.summary()).isEqualTo("best: Backend (ATS 78)");
        assertThat(r.data().path("best").path("baseCvId").asString()).isEqualTo("cv1");
    }

    @Test
    void tailorCvReturnsTheVersionToPropose() {
        UUID base = UUID.randomUUID();
        ToolResult r = run("tailor_cv", "{\"postingId\": \"" + POSTING + "\", \"baseCvId\": \"" + base + "\"}");

        assertThat(calls).containsExactly("tailor " + POSTING + " " + base);
        assertThat(r.data().path("cvVersionId").asString()).isEqualTo("v1");
        assertThat(r.summary()).isEqualTo("tailored CV, ATS 82");
    }

    @Test
    void proposeApplicationOnlyProposesAndPointsToTheQueue() {
        ToolResult r = run("propose_application", "{\"postingId\": \"" + POSTING + "\", \"cvVersionId\": \""
                + UUID.randomUUID() + "\", \"channel\": \"EMAIL\"}");

        assertThat(calls).singleElement().asString().startsWith("propose ").contains(POSTING.toString())
                .contains("\"channel\":\"EMAIL\"");
        assertThat(r.data().path("status").asString()).isEqualTo("PROPOSED");
        assertThat(r.data().path("applicationId").asString()).isEqualTo("a1");
        assertThat(r.data().path("postingTitle").asString()).isEqualTo("Junior Java Engineer at Valeo");
        assertThat(r.data().path("reviewPath").asString()).isEqualTo("/applications?tab=queue");
        assertThat(r.data().path("note").asString()).contains("Nothing was sent");
    }

    @Test
    void applicationStatsSummarisesTheCap() {
        assertThat(run("application_stats", "{}").summary()).isEqualTo("3 of 10 approved today");
    }

    @Test
    void recordFeedbackSendsTheUsersVerdict() {
        ToolResult r = run("record_feedback", "{\"postingId\": \"" + POSTING + "\", \"kind\": \"HIDDEN\"}");

        assertThat(calls).containsExactly("feedback " + POSTING + " HIDDEN");
        assertThat(r.summary()).isEqualTo("recorded hidden");
    }

    @Test
    void draftBulletsGoToTheVerifiedUserNeverAnotherOne() {
        ToolResult r = run("draft_bullets", """
                {"bullets": [{"section": "PROJECT", "group": "FitCrew", "text": "  Built a diet and workout tracker  ",
                              "skills": ["React"]}]}""");

        assertThat(calls).singleElement().asString().startsWith("drafts " + USER)
                .contains("\"text\":\"Built a diet and workout tracker\"");
        assertThat(r.data().path("count").asInt()).isEqualTo(1);
        assertThat(r.data().path("note").asString()).contains("confirms each one");
    }

    @Test
    void aMarkWhereAContactDetailWasTakenOutNeverReachesTheCv() {
        ToolResult drafts = run("draft_bullets", """
                {"bullets": [{"section": "PROJECT", "text": "Built a shop, see [contact hidden]"}]}""");
        ToolResult suggestion = run("suggest_bullet_improvements", """
                {"items": [{"bulletId": "0193e0a0-0000-7000-8000-0000000000b1", "proposedText": "Built it [contact hidden]"}]}""");

        assertThat(drafts.ok()).isFalse();
        assertThat(suggestion.ok()).isFalse();
        assertThat(calls).noneMatch(c -> c.startsWith("drafts") || c.startsWith("suggest"));
    }

    @Test
    void suggestionsCountTheFlaggedOnes() {
        ToolResult r = run("suggest_bullet_improvements", """
                {"items": [{"bulletId": "0193e0a0-0000-7000-8000-0000000000b1", "proposedText": "Designed 15 REST services"}]}""");

        assertThat(calls).first().isEqualTo("profile");
        assertThat(calls).hasSize(2).last().asString().startsWith("suggest " + USER).contains("\"createdBy\":\"AGENT\"");
        assertThat(r.summary()).isEqualTo("2 suggestions, 1 flagged");
    }

    @Test
    void theEmailDraftMarksSentencesThatDoNotTraceToTheProfile() {
        llm.task("""
                {"subject": "Application: Junior Java Engineer",
                 "sentences": [
                   {"text": "Dear Valeo team,", "kind": "courtesy"},
                   {"text": "At Acme I built 15 REST services with Spring Boot.", "kind": "claim", "factIds": ["b1"]},
                   {"text": "I also cut cloud costs by 60%.", "kind": "claim", "factIds": ["b1"]},
                   {"text": "Thank you for your time.", "kind": "courtesy"}]}""");

        ToolResult r = run("draft_application_email", "{\"postingId\": \"" + POSTING + "\"}");

        assertThat(r.data().path("to").asString()).isEqualTo("jobs@valeo.example");
        assertThat(r.data().path("untraceable").asInt()).isEqualTo(1);
        assertThat(r.data().path("body").asString()).contains("[CHECK: states 60").doesNotContain("[CHECK: states 15");
        assertThat(r.data().path("note").asString()).contains("Nothing was sent");
        assertThat(r.summary()).isEqualTo("draft ready, 1 sentence to check");
        // The posting reached the task prompt as delimited data, and only active bullets were offered as facts.
        String system = llm.taskRequests.getFirst().messages().getFirst().content();
        assertThat(system).contains("<tool_result name=\"posting\">").contains("[b1]").doesNotContain("[b2]");
        assertThat(system).doesNotContain("Omar Hassan");
        assertThat(r.data().toString()).doesNotContain("Omar Hassan");
        assertThat(llm.taskRequests.getFirst().purpose()).isEqualTo("email-draft");
    }

    @Test
    void interviewPrepDropsEvidenceIdsTheModelMadeUp() {
        llm.task("""
                {"topics": [{"topic": "REST APIs", "why": "the posting asks for REST", "questions": ["Design an API"],
                             "evidence": ["b1", "b404"]}],
                 "questionsToAsk": ["What does the team own?"]}""");

        ToolResult r = run("interview_prep", "{\"postingId\": \"" + POSTING + "\"}");

        JsonNode evidence = r.data().path("topics").get(0).path("evidence");
        assertThat(evidence).hasSize(1);
        assertThat(evidence.get(0).path("factId").asString()).isEqualTo("b1");
        assertThat(r.summary()).isEqualTo("1 topics to prepare");
    }

    @Test
    void aTaskPromptThatFailsValidationTwiceIsAnError() {
        llm.task("{\"subject\": \"x\"}").task("not json");

        assertThatThrownBy(() -> run("draft_application_email", "{\"postingId\": \"" + POSTING + "\"}"))
                .hasMessageContaining("failed validation twice");
        assertThat(llm.taskRequests).hasSize(2);
        assertThat(llm.taskRequests.get(1).messages().getLast().content()).contains("That answer was rejected");
    }
}
