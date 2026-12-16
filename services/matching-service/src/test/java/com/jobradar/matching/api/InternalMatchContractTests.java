package com.jobradar.matching.api;

import static com.jobradar.matching.Fixtures.NOW;
import static com.jobradar.matching.api.ApiFixtures.BULLET;
import static com.jobradar.matching.api.ApiFixtures.USER;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.application.MatchExplanation;
import com.jobradar.matching.application.MatchExplanation.BulletRef;
import com.jobradar.matching.application.MatchQueries;
import com.jobradar.matching.application.MatchRecord;
import com.jobradar.matching.application.MatchView;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.domain.BlendWeights;
import com.jobradar.matching.domain.Features;
import com.jobradar.matching.domain.PostingSnapshot;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Pins what the ranker reads from {@code GET /internal/matches/{userId}/{postingId}} to
 * {@code contracts/internal-match.json}: the posting id and the full feature vector under
 * {@code features}. Lenient, because the response also carries the user-facing detail, which may grow;
 * the ranker's tests parse the same file.
 */
@WebMvcTest(InternalMatchController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InternalMatchContractTests {

    static final UUID POSTING = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    MatchQueries queries;

    @Test
    void theInternalMatchCarriesTheFeatureVectorTheRankerTrainsOn() throws Exception {
        given(queries.detail(USER, POSTING)).willReturn(contractMatch());

        mvc.perform(get("/internal/matches/{userId}/{postingId}", USER, POSTING)
                        .with(jwt().jwt(j -> j.subject("ranker-service").claim("scope", "internal"))))
                .andExpect(status().isOk())
                .andExpect(content().json(new ClassPathResource("contracts/internal-match.json")
                        .getContentAsString(StandardCharsets.UTF_8), JsonCompareMode.LENIENT));
    }

    static MatchView contractMatch() {
        var posting = new PostingSnapshot(POSTING, "Junior Backend Engineer", "Instabug", "Cairo, Egypt", "HYBRID",
                "JUNIOR", "FULL_TIME", "Build Java and Spring Boot services.", 3200, "greenhouse", 0.9, null, null,
                NOW.minus(Duration.ofMinutes(90)), null);
        var features = new Features(0.9, 0.66, 1.0, 1.0, 1.0, 0.0, 0.8, 1.5, 3200.0, 0.85).toMap();
        var explanation = new MatchExplanation("In Egypt, junior", new BlendWeights(0.4, 0.2, 0.4),
                new BlendWeights(0.4, 0.2, 0.4), List.of(), List.of(new BulletRef(BULLET, 0.66)),
                "Strong Java and Spring Boot match");
        var record = new MatchRecord(USER, POSTING, true, null, 90.0, 70.0, 85.0, "Strong Java and Spring Boot match",
                83.33, features, explanation, null, List.of(BULLET), 6.12, "HOT", NOW, "ranker=lgbm-3;llm=fast",
                null);
        return new MatchView(new StoredMatch(record, posting), Band.HOT, 72.1, 90,
                List.of(new MatchView.BulletView(BULLET, "Built a Spring Boot API", 0.66)));
    }
}
