package com.jobradar.notification.api;

import static com.jobradar.notification.api.SliceSupport.EMAIL;
import static com.jobradar.notification.api.SliceSupport.USER;
import static com.jobradar.notification.api.SliceSupport.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.notification.application.PreferencesService;
import com.jobradar.notification.application.view.PreferencesView;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.PreferenceChanges;
import com.jobradar.notification.domain.QuietHours;
import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PreferencesController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class PreferencesControllerTests {

    static final PreferencesView VIEW = new PreferencesView(new PreferencesView.QuietHoursView("23:00", "07:00"),
            "Africa/Cairo", 85, 10, true, "08:00", Map.of(ChannelKind.NTFY, true, ChannelKind.EMAIL, false), EMAIL);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PreferencesService preferences;

    @Test
    void readsThePreferencesWithTheAccountEmail() throws Exception {
        given(preferences.view(USER, EMAIL)).willReturn(VIEW);

        mvc.perform(get("/notifications/preferences").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quietHours.start").value("23:00"))
                .andExpect(jsonPath("$.timezone").value("Africa/Cairo"))
                .andExpect(jsonPath("$.applyNowMinFit").value(85))
                .andExpect(jsonPath("$.channels.NTFY").value(true));
    }

    @Test
    void updatesWhatTheWebAppSends() throws Exception {
        given(preferences.update(eq(USER), eq(EMAIL), any())).willReturn(VIEW);

        mvc.perform(put("/notifications/preferences").with(user()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"quietHours": {"start": "23:00", "end": "07:00"}, "timezone": "Africa/Cairo",
                         "applyNowMinFit": 90, "channels": {"EMAIL": true}}"""))
                .andExpect(status().isOk());

        ArgumentCaptor<PreferenceChanges> changes = ArgumentCaptor.forClass(PreferenceChanges.class);
        then(preferences).should().update(eq(USER), eq(EMAIL), changes.capture());
        assertThat(changes.getValue().quietHours())
                .contains(new QuietHours(LocalTime.of(23, 0), LocalTime.of(7, 0)));
        assertThat(changes.getValue().applyNowMinFit()).isEqualTo(90);
        assertThat(changes.getValue().channels()).containsEntry(ChannelKind.EMAIL, true);
        assertThat(changes.getValue().dailyPushCap()).isNull();
    }

    @Test
    void nullQuietHoursSwitchesThemOff() throws Exception {
        given(preferences.update(eq(USER), eq(EMAIL), any())).willReturn(VIEW);

        mvc.perform(put("/notifications/preferences").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quietHours\": null, \"timezone\": \"Africa/Cairo\", \"applyNowMinFit\": 85}"))
                .andExpect(status().isOk());

        ArgumentCaptor<PreferenceChanges> changes = ArgumentCaptor.forClass(PreferenceChanges.class);
        then(preferences).should().update(eq(USER), eq(EMAIL), changes.capture());
        assertThat(changes.getValue().quietHours()).isEqualTo(Optional.empty());
    }

    @Test
    void refusesMalformedTimesAndThresholds() throws Exception {
        mvc.perform(put("/notifications/preferences").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quietHours\": {\"start\": \"25:00\", \"end\": \"07:00\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("quietHours.start"));
        mvc.perform(put("/notifications/preferences").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"applyNowMinFit\": 20}"))
                .andExpect(status().isBadRequest());

        then(preferences).should(never()).update(any(), any(), any());
    }
}
