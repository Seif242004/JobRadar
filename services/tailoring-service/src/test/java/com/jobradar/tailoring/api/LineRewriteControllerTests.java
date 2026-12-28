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
import com.jobradar.tailoring.application.LineRewriter;
import com.jobradar.tailoring.application.LineRewriter.Kind;
import com.jobradar.tailoring.application.LineRewriter.Line;
import com.jobradar.tailoring.application.LineRewriter.Wordings;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LineRewriteController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class LineRewriteControllerTests {

    static final String BODY = """
            {"kind": "BULLET", "text": "worked on an app", "title": "Trainee, Orbit Trading"}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    LineRewriter rewriter;

    @Test
    void returnsTheWordings() throws Exception {
        given(rewriter.rewrite(eq(USER), eq(new Line(Kind.BULLET, "worked on an app", "Trainee, Orbit Trading"))))
                .willReturn(new Wordings(List.of("Built an app"), "nvidia/nemotron"));

        mvc.perform(post("/cv-line").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.options[0]").value("Built an app"))
                .andExpect(jsonPath("$.model").value("nvidia/nemotron"));
    }

    @Test
    void withNoWordingItIs503SoTheRulesSuggestionStays() throws Exception {
        given(rewriter.rewrite(eq(USER), any())).willThrow(AiUnavailable.noUse());

        mvc.perform(post("/cv-line").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/ai-no-use"));
    }

    @Test
    void anEmptyOrEndlessLineIs400AndATokenIsNeeded() throws Exception {
        for (String text : List.of("", "a".repeat(801))) {
            mvc.perform(post("/cv-line").with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content(BODY.replace("worked on an app", text)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/cv-line").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }
}
