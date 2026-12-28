package com.jobradar.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.profile.application.PreferencesPatch;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PreferencesTest {

    private static final Instant MONDAY = Instant.parse("2026-12-28T08:00:00Z");
    private static final Instant TUESDAY = Instant.parse("2026-12-29T08:00:00Z");

    private static PreferencesPatch agree(Boolean aiConsent) {
        return new PreferencesPatch(null, null, null, null, null, null, null, null, null, null, aiConsent);
    }

    @Test
    void nobodyHasAgreedToTheAiUntilTheySaySo() {
        Preferences prefs = Preferences.create(UUID.randomUUID(), PreferenceValues.defaults(), MONDAY);
        assertThat(prefs.values().aiConsent()).isFalse();

        prefs.apply(agree(true).applyTo(prefs.values()), MONDAY);
        assertThat(prefs.values().aiConsent()).isTrue();

        // Another change keeps the answer and the day it was given.
        prefs.apply(agree(null).applyTo(prefs.values()), TUESDAY);
        assertThat(ReflectionTestUtils.getField(prefs, "aiConsentAt")).isEqualTo(MONDAY);

        prefs.apply(agree(false).applyTo(prefs.values()), TUESDAY);
        assertThat(prefs.values().aiConsent()).isFalse();
        assertThat(ReflectionTestUtils.getField(prefs, "aiConsentAt")).isNull();
    }
}
