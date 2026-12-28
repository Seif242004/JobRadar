package com.jobradar.tailoring.api;

import static com.jobradar.tailoring.api.ApiFixtures.USER;
import static com.jobradar.tailoring.api.ApiFixtures.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.tailoring.application.AiUnavailable;
import com.jobradar.tailoring.application.CvPlanner;
import com.jobradar.tailoring.application.CvPlanner.EntryOrder;
import com.jobradar.tailoring.application.CvPlanner.Plan;
import com.jobradar.tailoring.application.CvPlanner.SkillLine;
import com.jobradar.tailoring.application.port.DownstreamException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CvPlanController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class CvPlanControllerTests {

    static final String BODY = """
            {"job": {"title": "Backend Engineer", "company": "Acme", "text": "Java"},
             "cv": {"summary": "Student.", "skills": [{"label": "Languages", "items": ["Python", "Java"]}],
                    "entries": [{"key": "job-1", "heading": "Intern", "bullets": ["Built an API."]}]}}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CvPlanner planner;

    @Test
    void returnsThePlan() throws Exception {
        given(planner.plan(eq(USER), any(), any())).willReturn(new Plan(
                List.of(new SkillLine("Languages", List.of("Java", "Python"))), List.of(new EntryOrder("job-1", List.of(0))),
                null, "nvidia/nemotron", List.of()));

        mvc.perform(post("/cv-plan").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.skills[0].items[0]").value("Java"))
                .andExpect(jsonPath("$.entries[0].key").value("job-1"))
                .andExpect(jsonPath("$.model").value("nvidia/nemotron"));
    }

    @Test
    void aModelThatDidNotAnswerIsNotCalledMissing() throws Exception {
        given(planner.plan(eq(USER), any(), any())).willThrow(AiUnavailable.because(
                new DownstreamException("llm-gateway", DownstreamException.UNAVAILABLE, "too slow")));

        mvc.perform(post("/cv-plan").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/ai-busy"));
    }

    @Test
    void aJobWithoutATitleIs400AndATokenIsNeeded() throws Exception {
        mvc.perform(post("/cv-plan").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("\"Backend Engineer\"", "\"\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/cv-plan").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }
}
