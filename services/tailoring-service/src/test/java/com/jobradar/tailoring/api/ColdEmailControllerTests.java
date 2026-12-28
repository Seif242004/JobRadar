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
import com.jobradar.tailoring.application.ColdEmailWriter;
import com.jobradar.tailoring.application.ColdEmailWriter.Draft;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ColdEmailController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class ColdEmailControllerTests {

    static final String BODY = """
            {"job": {"title": "Backend Engineer", "company": "Acme", "text": "Java"},
             "sender": {"name": "Nour Adel", "summary": "Student.", "skills": ["Java"], "highlights": ["Built an API."]},
             "company": {"note": "Payment software."}}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ColdEmailWriter writer;

    @Test
    void returnsTheDraft() throws Exception {
        given(writer.write(eq(USER), any(), any(), any()))
                .willReturn(new Draft("Backend Engineer role at Acme", "Hi Acme team,", "nvidia/nemotron"));

        mvc.perform(post("/cold-email").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("Backend Engineer role at Acme"))
                .andExpect(jsonPath("$.body").value("Hi Acme team,"))
                .andExpect(jsonPath("$.model").value("nvidia/nemotron"));
    }

    @Test
    void withNoAiModelItIs503SoTheWebAppUsesItsTemplate() throws Exception {
        given(writer.write(eq(USER), any(), any(), any())).willThrow(AiUnavailable.notSetUp());

        mvc.perform(post("/cold-email").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/no-model-set-up"));
    }

    @Test
    void aJobWithoutATitleIs400AndATokenIsNeeded() throws Exception {
        mvc.perform(post("/cold-email").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("\"Backend Engineer\"", "\"\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/cold-email").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }
}
