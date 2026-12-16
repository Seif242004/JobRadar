package com.jobradar.ingestion.api;

import static com.jobradar.ingestion.api.ApiFixtures.POSTING;
import static com.jobradar.ingestion.api.ApiFixtures.service;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.PostingQueryService;
import com.jobradar.ingestion.domain.JobType;
import com.jobradar.ingestion.domain.Level;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.TrustAssessment;
import com.jobradar.ingestion.domain.TrustFlag;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Pins the wire form of {@code GET /internal/postings/{id}} to {@code contracts/internal-posting.json}.
 * Matching, tailoring, application and notification parse that same file in their client tests, so a
 * change here that breaks one of them fails this test first (docs/v2/16-internal-apis.md).
 */
@WebMvcTest(InternalPostingController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InternalPostingContractTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PostingQueryService queries;

    /** The posting behind the fixture: pay-to-apply alone, so it sits on the threshold and is still low trust. */
    static Posting contractPosting() {
        String url = "https://boards.greenhouse.io/instabug/jobs/4021";
        return new Posting(POSTING, "greenhouse", "greenhouse:instabug", "instabug:4021", UUID.randomUUID(),
                "Instabug", "Junior Backend Engineer", "Cairo, Egypt", RemotePolicy.HYBRID, Level.JUNIOR,
                JobType.FULL_TIME, "Build Java and Spring Boot services. A refundable registration fee is required.",
                url, ApplyChannel.EMAIL, "careers@instabug.com", url, "hash",
                Instant.parse("2026-12-14T08:00:00Z"), Instant.parse("2026-12-14T09:30:00Z"),
                Instant.parse("2026-12-16T09:30:00Z"), null, null, 0, Instant.parse("2026-12-31T21:59:59Z"),
                new TrustAssessment(0.4, List.of(TrustFlag.PAY_TO_APPLY, TrustFlag.LOW_TRUST)), null);
    }

    @Test
    void onePostingMatchesTheContractFixture() throws Exception {
        given(queries.get(POSTING)).willReturn(contractPosting());

        mvc.perform(get("/internal/postings/{id}", POSTING).with(service()))
                .andExpect(status().isOk())
                .andExpect(content().json(fixture("internal-posting.json"), JsonCompareMode.STRICT));
    }

    @Test
    void aBatchWrapsTheSameShapeInItems() throws Exception {
        given(queries.batch(List.of(POSTING))).willReturn(List.of(contractPosting()));

        mvc.perform(post("/internal/postings/batch").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[\"" + POSTING + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"items\":[" + fixture("internal-posting.json") + "]}",
                        JsonCompareMode.STRICT));
    }

    static String fixture(String name) throws IOException {
        return new ClassPathResource("contracts/" + name).getContentAsString(StandardCharsets.UTF_8);
    }
}
