package com.jobradar.matching.api;

import static com.jobradar.matching.api.ApiFixtures.USER;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.matching.application.SemanticSearch;
import com.jobradar.matching.application.port.PostingStore.SimilarPosting;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(SearchController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class SearchControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SemanticSearch search;

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    @Test
    void findsOpenPostingsByMeaning() throws Exception {
        UUID postingId = UUID.randomUUID();
        given(search.search(USER, "kotlin backend internship", 10))
                .willReturn(List.of(new SimilarPosting(postingId, "Backend Intern", "Acme", 0.81234)));

        mvc.perform(get("/search/semantic").param("q", "kotlin backend internship").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].postingId").value(postingId.toString()))
                .andExpect(jsonPath("$.items[0].similarity").value(0.812));
    }

    @Test
    void theLimitIsCappedAt50() throws Exception {
        given(search.search(any(), any(), anyInt())).willReturn(List.of());

        mvc.perform(get("/search/semantic").param("q", "java").param("limit", "500").with(user()))
                .andExpect(status().isOk());

        then(search).should().search(USER, "java", 50);
    }

    @Test
    void aBlankOrHugeQueryIsABadRequest() throws Exception {
        mvc.perform(get("/search/semantic").param("q", "  ").with(user())).andExpect(status().isBadRequest());
        mvc.perform(get("/search/semantic").param("q", "x".repeat(501)).with(user())).andExpect(status().isBadRequest());

        then(search).should(never()).search(any(), any(), anyInt());
    }

    @Test
    void aSpentEmbeddingBudgetIsAServiceUnavailable() throws Exception {
        given(search.search(any(), any(), anyInt())).willThrow(ApiException.unavailable("budget-exhausted",
                "Search budget exhausted", "try again tomorrow"));

        mvc.perform(get("/search/semantic").param("q", "java").with(user())).andExpect(status().isServiceUnavailable());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/search/semantic").param("q", "java")).andExpect(status().isUnauthorized());
    }
}
