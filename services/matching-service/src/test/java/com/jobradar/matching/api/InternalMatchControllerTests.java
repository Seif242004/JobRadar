package com.jobradar.matching.api;

import static com.jobradar.matching.api.ApiFixtures.USER;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.matching.application.MatchQueries;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(InternalMatchController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InternalMatchControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    MatchQueries queries;

    @Test
    void aServiceSeesTheFeatureVector() throws Exception {
        var view = ApiFixtures.hotMatch();
        var postingId = view.stored().posting().id();
        given(queries.detail(USER, postingId)).willReturn(view);

        mvc.perform(get("/internal/matches/{userId}/{postingId}", USER, postingId)
                        .with(jwt().jwt(j -> j.subject("ranker-service").claim("scope", "internal"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.features.embeddingFit").value(0.9))
                .andExpect(jsonPath("$.explanation.degraded[0]").value("llm:budget-exhausted"));
    }

    @Test
    void aUserTokenCannotReadInternalMatches() throws Exception {
        mvc.perform(get("/internal/matches/{userId}/{postingId}", USER, USER)
                        .with(jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")))))
                .andExpect(status().isForbidden());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/internal/matches/{userId}/{postingId}", USER, USER)).andExpect(status().isUnauthorized());
    }
}
