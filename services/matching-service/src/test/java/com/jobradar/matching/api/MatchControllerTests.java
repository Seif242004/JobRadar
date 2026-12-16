package com.jobradar.matching.api;

import static com.jobradar.matching.api.ApiFixtures.USER;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.FeedbackService;
import com.jobradar.matching.application.MatchQueries;
import com.jobradar.matching.application.MatchQueries.MatchStats;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(MatchController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class MatchControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    MatchQueries queries;

    @MockitoBean
    FeedbackService feedback;

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    @Test
    void listsTheCallersMatchesWithTheBandAndPriorityComputedNow() throws Exception {
        var view = ApiFixtures.hotMatch();
        given(queries.list(USER, Band.HOT, null, null, 20)).willReturn(CursorPage.of(List.of(view), "next"));

        mvc.perform(get("/matches").param("band", "HOT").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].postingId").value(view.stored().posting().id().toString()))
                .andExpect(jsonPath("$.items[0].band").value("HOT"))
                .andExpect(jsonPath("$.items[0].priority").value(72.12))
                .andExpect(jsonPath("$.items[0].fitScore").value(83.33))
                .andExpect(jsonPath("$.items[0].ageMinutes").value(90))
                .andExpect(jsonPath("$.items[0].feedback").value("SAVED"))
                .andExpect(jsonPath("$.items[0].reason").value("Embedding match with 5 profile bullets"))
                .andExpect(jsonPath("$.nextCursor").value("next"));
    }

    @Test
    void theLimitIsClamped() throws Exception {
        given(queries.list(any(), any(), any(), any(), anyInt())).willReturn(CursorPage.of(List.of(), null));

        mvc.perform(get("/matches").param("limit", "1000").with(user())).andExpect(status().isOk());

        then(queries).should().list(USER, null, null, null, 100);
    }

    @Test
    void anUnknownBandIsABadRequest() throws Exception {
        mvc.perform(get("/matches").param("band", "LUKEWARM").with(user())).andExpect(status().isBadRequest());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/matches")).andExpect(status().isUnauthorized());
    }

    @Test
    void theDetailExplainsTheScoreButHidesTheFeatureVector() throws Exception {
        var view = ApiFixtures.hotMatch();
        UUID postingId = view.stored().posting().id();
        given(queries.detail(USER, postingId)).willReturn(view);

        mvc.perform(get("/matches/{postingId}", postingId).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.explanation.signals.embedding").value(90.0))
                .andExpect(jsonPath("$.explanation.signals.ranker").value(70.0))
                .andExpect(jsonPath("$.explanation.signals.llm").doesNotExist())
                .andExpect(jsonPath("$.explanation.weights.llm").value(0.0))
                .andExpect(jsonPath("$.explanation.configuredWeights.llm").value(0.4))
                .andExpect(jsonPath("$.explanation.degraded[0]").value("llm:budget-exhausted"))
                .andExpect(jsonPath("$.explanation.bestBullets[0].text").value("Built a Spring Boot API"))
                .andExpect(jsonPath("$.explanation.trust.score").value(0.9))
                .andExpect(jsonPath("$.features").doesNotExist());
    }

    @Test
    void anUnknownMatchIs404() throws Exception {
        UUID postingId = UUID.randomUUID();
        given(queries.detail(USER, postingId)).willThrow(ApiException.notFound("Match", postingId));

        mvc.perform(get("/matches/{postingId}", postingId).with(user())).andExpect(status().isNotFound());
    }

    @Test
    void recordsFeedback() throws Exception {
        UUID postingId = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        given(feedback.record(USER, postingId, FeedbackKind.APPLIED))
                .willReturn(new FeedbackService.Receipt(id, postingId, FeedbackKind.APPLIED, Fixtures.NOW));

        mvc.perform(post("/matches/{postingId}/feedback", postingId).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"APPLIED\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.kind").value("APPLIED"));
    }

    @Test
    void feedbackWithoutAKindIsABadRequest() throws Exception {
        mvc.perform(post("/matches/{postingId}/feedback", UUID.randomUUID()).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        then(feedback).should(never()).record(any(), any(), isNull());
    }

    @Test
    void statsCountEachBand() throws Exception {
        given(queries.stats(USER)).willReturn(new MatchStats(Map.of(Band.HOT, 2L, Band.WARM, 3L), 1, 5));

        mvc.perform(get("/matches/stats").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.perBand.HOT").value(2))
                .andExpect(jsonPath("$.newHotToday").value(1))
                .andExpect(jsonPath("$.total").value(5));
    }
}
