package com.jobradar.ingestion.api;

import static com.jobradar.ingestion.api.ApiFixtures.POSTING;
import static com.jobradar.ingestion.api.ApiFixtures.USER;
import static com.jobradar.ingestion.api.ApiFixtures.service;
import static com.jobradar.ingestion.api.ApiFixtures.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.ManualPostingRequest;
import com.jobradar.ingestion.application.ManualPostingResult;
import com.jobradar.ingestion.application.ManualPostingService;
import com.jobradar.ingestion.application.PostingFilter;
import com.jobradar.ingestion.application.PostingQueryService;
import com.jobradar.ingestion.application.port.PageReadException;
import com.jobradar.ingestion.domain.Level;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PostingController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class PostingControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PostingQueryService queries;

    @MockitoBean
    ManualPostingService manual;

    @Test
    void searchesWithFiltersAndReturnsSummaries() throws Exception {
        PostingFilter filter = new PostingFilter("java -senior", "greenhouse", RemotePolicy.REMOTE, Level.JUNIOR,
                Instant.parse("2026-11-01T00:00:00Z"), 0.5, false);
        given(queries.search(filter, "c1", 10)).willReturn(CursorPage.of(List.of(ApiFixtures.posting()), "c2"));

        mvc.perform(get("/postings").with(user())
                        .param("q", "java -senior").param("source", "greenhouse").param("remotePolicy", "remote")
                        .param("level", "JUNIOR").param("postedAfter", "2026-11-01").param("minTrust", "0.5")
                        .param("cursor", "c1").param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(POSTING.toString()))
                .andExpect(jsonPath("$.items[0].title").value("Backend Engineer"))
                .andExpect(jsonPath("$.items[0].description").doesNotExist())
                .andExpect(jsonPath("$.nextCursor").value("c2"));
    }

    @Test
    void anUnknownEnumValueIsABadRequest() throws Exception {
        mvc.perform(get("/postings").with(user()).param("remotePolicy", "sometimes"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsOnePostingWithItsTrust() throws Exception {
        given(queries.page(POSTING)).willReturn(ApiFixtures.posting());

        mvc.perform(get("/postings/{id}", POSTING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applyChannel").value("ATS"))
                .andExpect(jsonPath("$.trust.score").value(0.35))
                .andExpect(jsonPath("$.trust.lowTrust").value(true))
                .andExpect(jsonPath("$.trust.flags.length()").value(1))
                .andExpect(jsonPath("$.trust.flags[0]").value("PAY_TO_APPLY"));
    }

    @Test
    void anUnknownPostingIsNotFound() throws Exception {
        given(queries.page(POSTING)).willThrow(ApiException.notFound("Posting", POSTING));

        mvc.perform(get("/postings/{id}", POSTING).with(user())).andExpect(status().isNotFound());
    }

    @Test
    void addsAManualPostingForTheCaller() throws Exception {
        given(manual.submit(eq(USER), eq("k-1"), any())).willReturn(new ManualPostingResult(ApiFixtures.posting(), true));

        mvc.perform(post("/postings/manual").with(user()).header("Idempotency-Key", "k-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://acme.com/careers/1\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/postings/" + POSTING))
                .andExpect(jsonPath("$.id").value(POSTING.toString()));

        then(manual).should().submit(USER, "k-1", new ManualPostingRequest("https://acme.com/careers/1", null, null, null, null));
    }

    @Test
    void aKnownPostingIsOk() throws Exception {
        given(manual.submit(eq(USER), isNull(), any())).willReturn(new ManualPostingResult(ApiFixtures.posting(), false));

        mvc.perform(post("/postings/manual").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Title: Backend Engineer\",\"companyName\":\"GitLab\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void pageProblemsMapToProblemDetails() throws Exception {
        given(manual.submit(any(), any(), any()))
                .willThrow(new PageReadException(PageReadException.Reason.BLOCKED_HOST, "no"))
                .willThrow(new PageReadException(PageReadException.Reason.ROBOTS_DISALLOWED, "no"))
                .willThrow(new PageReadException(PageReadException.Reason.UNREACHABLE, "no"));

        String body = "{\"url\":\"https://www.linkedin.com/jobs/view/1\"}";
        mvc.perform(post("/postings/manual").with(user()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/host-not-fetched"));
        mvc.perform(post("/postings/manual").with(user()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/robots-disallowed"));
        mvc.perform(post("/postings/manual").with(user()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadGateway());
    }

    @Test
    void aServiceTokenCannotAddPostings() throws Exception {
        mvc.perform(post("/postings/manual").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://acme.com/1\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/postings")).andExpect(status().isUnauthorized());
    }
}
