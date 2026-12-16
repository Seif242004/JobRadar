package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.NOW;
import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.service;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.BulletInput;
import com.jobradar.profile.application.BulletService;
import com.jobradar.profile.application.ProfileQueryService;
import com.jobradar.profile.application.SuggestionInput;
import com.jobradar.profile.application.SuggestionService;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.application.view.PreferencesView;
import com.jobradar.profile.application.view.ProfileView;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.SuggestionAuthor;
import java.util.List;
import java.util.UUID;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(InternalProfileController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InternalProfileControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ProfileQueryService queries;

    @MockitoBean
    SuggestionService suggestions;

    @MockitoBean
    BulletService bullets;

    @Test
    void servicesReadTheProfile() throws Exception {
        given(queries.forService(USER)).willReturn(new ProfileView(USER, HeaderView.of(HeaderValues.empty()),
                PreferencesView.of(PreferenceValues.defaults(), null),
                List.of(SliceSupport.bullet(UUID.randomUUID(), BulletStatus.ACTIVE, BulletSource.MANUAL)),
                List.of(), List.of(), List.of(), NOW));
        mvc.perform(get("/internal/profiles/{userId}", USER).with(service()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bullets[0].status").value("ACTIVE"));
    }

    @Test
    void usersCannotCallInternalEndpoints() throws Exception {
        mvc.perform(get("/internal/profiles/{userId}", USER).with(user())).andExpect(status().isForbidden());
        mvc.perform(post("/internal/profiles/{userId}/suggestions", USER).with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": [{\"bulletId\": \"%s\", \"proposedText\": \"x\"}]}".formatted(USER)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/profiles/{userId}", USER)).andExpect(status().isUnauthorized());
        then(queries).should(never()).forService(any());
        then(suggestions).should(never()).propose(any(), any(), any());
    }

    @Test
    void proposesSuggestionsAsTheAgentByDefault() throws Exception {
        UUID bulletId = UUID.randomUUID();
        given(suggestions.propose(eq(USER), any(), eq(SuggestionAuthor.AGENT))).willReturn(List.of());

        mvc.perform(post("/internal/profiles/{userId}/suggestions", USER).with(service())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items": [
                                  {"bulletId": "%s", "proposedText": "Built 15+ RESTful services.", "rationale": "verb"},
                                  {"section": "PROJECT", "group": "JobRadar", "proposedText": "Wrote a CV parser."}
                                ]}
                                """.formatted(bulletId)))
                .andExpect(status().isCreated());

        then(suggestions).should().propose(USER, List.of(
                new SuggestionInput(bulletId, null, null, "Built 15+ RESTful services.", "verb"),
                new SuggestionInput(null, BulletSection.PROJECT, "JobRadar", "Wrote a CV parser.", null)),
                SuggestionAuthor.AGENT);
    }

    @Test
    void validatesSuggestions() throws Exception {
        mvc.perform(post("/internal/profiles/{userId}/suggestions", USER).with(service())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"items\": []}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/internal/profiles/{userId}/suggestions", USER).with(service())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": [{\"proposedText\": \"%s\"}]}".formatted("x".repeat(1001))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void addsAgentDrafts() throws Exception {
        given(bullets.addAgentDrafts(eq(USER), any())).willReturn(List.of(
                SliceSupport.bullet(UUID.randomUUID(), BulletStatus.DRAFT, BulletSource.AGENT)));

        mvc.perform(post("/internal/profiles/{userId}/bullets/drafts", USER).with(service())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bullets\": [{\"section\": \"PROJECT\", \"text\": \"Built JobRadar.\"}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].status").value("DRAFT"))
                .andExpect(jsonPath("$[0].source").value("AGENT"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<BulletInput>> inputs = ArgumentCaptor.forClass(List.class);
        then(bullets).should().addAgentDrafts(eq(USER), inputs.capture());
        assertThat(inputs.getValue()).containsExactly(BulletInput.of(BulletSection.PROJECT, null, "Built JobRadar."));
    }

    @Test
    void draftsAreValidatedLikeUserBullets() throws Exception {
        mvc.perform(post("/internal/profiles/{userId}/bullets/drafts", USER).with(service())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"bullets\": [{\"text\": \"no section\"}]}"))
                .andExpect(status().isBadRequest());
        then(bullets).should(never()).addAgentDrafts(any(), any());
    }
}
