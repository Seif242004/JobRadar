package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.NOW;
import static com.jobradar.profile.api.SliceSupport.PROBLEMS;
import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.SuggestionService;
import com.jobradar.profile.application.view.SuggestionView;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.SuggestionAuthor;
import com.jobradar.profile.domain.SuggestionFlag;
import com.jobradar.profile.domain.SuggestionStatus;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SuggestionController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class SuggestionControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SuggestionService suggestions;

    @Test
    void listsPendingSuggestionsWithTheirFlags() throws Exception {
        given(suggestions.list(USER, SuggestionStatus.PENDING)).willReturn(List.of(suggestion(SuggestionStatus.PENDING)));
        mvc.perform(get("/profiles/me/suggestions").param("status", "PENDING").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].flags[0]").value("NEW_SKILL"))
                .andExpect(jsonPath("$[0].flagDetails[0]").value("NEW_SKILL: Kubernetes"));
    }

    @Test
    void acceptingWithoutABodyDoesNotAcknowledgeFlags() throws Exception {
        UUID id = UUID.randomUUID();
        given(suggestions.accept(USER, id, false)).willThrow(ApiException.conflict("flags-not-acknowledged",
                "Suggestion has warnings", "review the warnings"));
        mvc.perform(post("/profiles/me/suggestions/{id}/accept", id).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "flags-not-acknowledged"));
    }

    @Test
    void acceptsWithAnAcknowledgement() throws Exception {
        UUID id = UUID.randomUUID();
        given(suggestions.accept(USER, id, true)).willReturn(new SuggestionService.Accepted(
                suggestion(SuggestionStatus.ACCEPTED),
                SliceSupport.bullet(UUID.randomUUID(), BulletStatus.ACTIVE, BulletSource.MANUAL)));
        mvc.perform(post("/profiles/me/suggestions/{id}/accept", id).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"acknowledgeFlags\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.bullet.status").value("ACTIVE"));
    }

    @Test
    void rejects() throws Exception {
        UUID id = UUID.randomUUID();
        given(suggestions.reject(USER, id)).willReturn(suggestion(SuggestionStatus.REJECTED));
        mvc.perform(post("/profiles/me/suggestions/{id}/reject", id).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        then(suggestions).should().reject(USER, id);
    }

    @Test
    void rejectsAnUnknownStatusFilter() throws Exception {
        mvc.perform(get("/profiles/me/suggestions").param("status", "MAYBE").with(user()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/profiles/me/suggestions")).andExpect(status().isUnauthorized());
    }

    private static SuggestionView suggestion(SuggestionStatus status) {
        return new SuggestionView(UUID.randomUUID(), UUID.randomUUID(), BulletSection.EXPERIENCE, "Acme",
                "Built services.", "Built services on Kubernetes.", "more specific",
                List.of(SuggestionFlag.NEW_SKILL), List.of("NEW_SKILL: Kubernetes"), status, SuggestionAuthor.AGENT,
                NOW, status == SuggestionStatus.PENDING ? null : NOW);
    }
}
