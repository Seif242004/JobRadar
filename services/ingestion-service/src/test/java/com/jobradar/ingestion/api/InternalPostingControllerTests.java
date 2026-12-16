package com.jobradar.ingestion.api;

import static com.jobradar.ingestion.api.ApiFixtures.POSTING;
import static com.jobradar.ingestion.api.ApiFixtures.service;
import static com.jobradar.ingestion.api.ApiFixtures.user;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.ingestion.application.PostingQueryService;
import com.jobradar.ingestion.domain.TrustAssessment;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(InternalPostingController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InternalPostingControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PostingQueryService queries;

    @Test
    void aServiceReadsOnePosting() throws Exception {
        given(queries.get(POSTING)).willReturn(ApiFixtures.posting());

        mvc.perform(get("/internal/postings/{id}", POSTING).with(service()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(POSTING.toString()))
                .andExpect(jsonPath("$.description").value("Build things."));
    }

    @Test
    void aServiceReadsABatch() throws Exception {
        UUID other = UUID.randomUUID();
        given(queries.batch(List.of(POSTING, other))).willReturn(List.of(ApiFixtures.posting(),
                ApiFixtures.posting(other, TrustAssessment.CLEAN)));

        mvc.perform(post("/internal/postings/batch").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[\"" + POSTING + "\",\"" + other + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].trust.score").value(1.0));
    }

    @Test
    void aBatchOverTheLimitIsRejected() throws Exception {
        String ids = IntStream.range(0, 201).mapToObj(i -> "\"" + UUID.randomUUID() + "\"").collect(Collectors.joining(","));

        mvc.perform(post("/internal/postings/batch").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + ids + "]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aUserTokenCannotUseInternalEndpoints() throws Exception {
        mvc.perform(get("/internal/postings/{id}", POSTING).with(user())).andExpect(status().isForbidden());
    }
}
