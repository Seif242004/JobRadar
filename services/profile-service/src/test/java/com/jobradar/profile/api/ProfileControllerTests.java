package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.NOW;
import static com.jobradar.profile.api.SliceSupport.PROBLEMS;
import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.CvPreferencesService;
import com.jobradar.profile.application.HeaderService;
import com.jobradar.profile.domain.CvPreferenceInference;
import com.jobradar.profile.application.OnboardingService;
import com.jobradar.profile.application.PreferencesPatch;
import com.jobradar.profile.application.PreferencesService;
import com.jobradar.profile.application.ProfileQueryService;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.application.view.PreferencesView;
import com.jobradar.profile.application.view.ProfileView;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.starter.web.ApiException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ProfileController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class ProfileControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ProfileQueryService queries;

    @MockitoBean
    PreferencesService preferences;

    @MockitoBean
    HeaderService headers;

    @MockitoBean
    OnboardingService onboarding;

    @MockitoBean
    CvPreferencesService cvPreferences;

    @Test
    void suggestsPreferencesFromTheCvWithoutSavingThem() throws Exception {
        given(cvPreferences.suggest(USER)).willReturn(CvPreferenceInference.infer(
                List.of("Java, Spring Boot, Hibernate, PostgreSQL"), List.of("BSc Computer Engineering, 2022 - 2027"),
                LocalDate.of(2026, 12, 17)));

        mvc.perform(get("/profiles/me/preferences/from-cv").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("Java Backend Developer"))
                .andExpect(jsonPath("$.stage").value("STUDENT"))
                .andExpect(jsonPath("$.graduationYear").value(2027));
        then(preferences).shouldHaveNoInteractions();
    }

    @Test
    void returnsTheCallersProfile() throws Exception {
        given(queries.forOwner(USER)).willReturn(new ProfileView(USER, HeaderView.of(HeaderValues.empty()),
                PreferencesView.of(PreferenceValues.defaults(), null),
                List.of(SliceSupport.bullet(UUID.randomUUID(), BulletStatus.DRAFT, BulletSource.PDF_IMPORT)),
                List.of(), List.of(), List.of(), NOW));

        mvc.perform(get("/profiles/me").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER.toString()))
                .andExpect(jsonPath("$.preferences.maxPostingAgeDays").value(21))
                .andExpect(jsonPath("$.preferences.timezone").value("Africa/Cairo"))
                .andExpect(jsonPath("$.bullets[0].status").value("DRAFT"));
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/profiles/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void replacesPreferencesWithDefaultsForMissingFields() throws Exception {
        given(preferences.replace(eq(USER), any())).willReturn(PreferencesView.of(PreferenceValues.defaults(), null));

        mvc.perform(put("/profiles/me/preferences").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"Backend Engineer\"], \"remote\": [\"REMOTE\"]}"))
                .andExpect(status().isOk());

        ArgumentCaptor<PreferenceValues> values = ArgumentCaptor.forClass(PreferenceValues.class);
        then(preferences).should().replace(eq(USER), values.capture());
        assertThat(values.getValue().dailyApplicationCap()).isEqualTo(10);
        assertThat(values.getValue().roles()).containsExactly("Backend Engineer");
    }

    @Test
    void patchesOnlyTheGivenFields() throws Exception {
        given(preferences.patch(eq(USER), any())).willReturn(PreferencesView.of(PreferenceValues.defaults(), null));

        mvc.perform(patch("/profiles/me/preferences").with(user()).contentType("application/merge-patch+json")
                        .content("{\"dailyApplicationCap\": 3}"))
                .andExpect(status().isOk());

        ArgumentCaptor<PreferencesPatch> patch = ArgumentCaptor.forClass(PreferencesPatch.class);
        then(preferences).should().patch(eq(USER), patch.capture());
        assertThat(patch.getValue().dailyApplicationCap()).isEqualTo(3);
        assertThat(patch.getValue().roles()).isNull();
    }

    @Test
    void validatesPreferences() throws Exception {
        mvc.perform(put("/profiles/me/preferences").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dailyApplicationCap\": 0, \"maxPostingAgeDays\": 1000}"))
                .andExpect(status().isBadRequest());
        then(preferences).should(never()).replace(any(), any());
    }

    @Test
    void validatesTheHeader() throws Exception {
        mvc.perform(put("/profiles/me/header").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"not-an-email\", \"links\": [{\"label\": \"x\", \"url\": \"ftp://x\"}]}"))
                .andExpect(status().isBadRequest());
        then(headers).should(never()).replace(any(), any());
    }

    @Test
    void replacesTheHeader() throws Exception {
        given(headers.replace(eq(USER), any())).willAnswer(inv -> HeaderView.of(inv.getArgument(1)));
        mvc.perform(put("/profiles/me/header").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName": "Jane Doe", "email": "jane@example.com",
                                 "links": [{"label": "GitHub", "url": "https://github.com/jane"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Jane Doe"))
                .andExpect(jsonPath("$.links[0].url").value("https://github.com/jane"));
    }

    @Test
    void completingOpenOnboardingIsAConflict() throws Exception {
        given(onboarding.complete(USER)).willThrow(ApiException.conflict("onboarding-incomplete",
                "Onboarding is not finished", "these steps are still open: bullets"));
        mvc.perform(post("/profiles/me/onboarding/complete").with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "onboarding-incomplete"));
    }
}
