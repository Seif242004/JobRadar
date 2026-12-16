package com.jobradar.tailoring.api;

import static com.jobradar.tailoring.api.ApiFixtures.USER;
import static com.jobradar.tailoring.api.ApiFixtures.user;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.AtsService;
import com.jobradar.tailoring.application.BaseCvScore;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AtsController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class AtsControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AtsService ats;

    @Test
    void comparesTheCallersBaseCvsForAPosting() throws Exception {
        given(ats.compare(USER, Fixtures.POSTING)).willReturn(new AtsService.AtsComparison(Fixtures.POSTING, List.of(
                new BaseCvScore(Fixtures.BACKEND_CV, "Backend", 81.2, List.of("Java"), List.of("Kubernetes")),
                new BaseCvScore(Fixtures.GRAPHICS_CV, "Graphics", 20.0, List.of(), List.of("Java")))));

        mvc.perform(get("/ats/{postingId}", Fixtures.POSTING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.postingId").value(Fixtures.POSTING.toString()))
                .andExpect(jsonPath("$.results[0].baseCvId").value(Fixtures.BACKEND_CV.toString()))
                .andExpect(jsonPath("$.results[0].name").value("Backend"))
                .andExpect(jsonPath("$.results[0].score").value(81.2))
                .andExpect(jsonPath("$.results[0].matchedKeywords[0]").value("Java"))
                .andExpect(jsonPath("$.results[0].missingKeywords[0]").value("Kubernetes"))
                .andExpect(jsonPath("$.results[1].name").value("Graphics"));
    }

    @Test
    void anUnknownPostingIs404() throws Exception {
        given(ats.compare(USER, Fixtures.POSTING)).willThrow(ApiException.notFound("Posting", Fixtures.POSTING));
        mvc.perform(get("/ats/{postingId}", Fixtures.POSTING).with(user())).andExpect(status().isNotFound());
    }

    @Test
    void aMalformedIdIs400AndATokenIsNeeded() throws Exception {
        mvc.perform(get("/ats/not-a-uuid").with(user())).andExpect(status().isBadRequest());
        mvc.perform(get("/ats/{postingId}", Fixtures.POSTING)).andExpect(status().isUnauthorized());
    }
}
