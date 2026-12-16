package com.jobradar.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class OnboardingStatusTest {

    @Test
    void aNewProfileHasEveryStepOpen() {
        OnboardingStatus status = OnboardingStatus.evaluate(new OnboardingStatus.Facts(false, false, 0, 0, 0, null), 5);
        assertThat(status.ready()).isFalse();
        assertThat(status.completed()).isFalse();
        assertThat(status.missingSteps()).containsExactly("header", "bullets", "preferences", "trackOrBaseCv");
    }

    @Test
    void needsAtLeastTheRequiredNumberOfActiveBullets() {
        assertThat(OnboardingStatus.evaluate(new OnboardingStatus.Facts(true, true, 4, 1, 0, null), 5).bullets()).isFalse();
        assertThat(OnboardingStatus.evaluate(new OnboardingStatus.Facts(true, true, 5, 1, 0, null), 5).bullets()).isTrue();
    }

    @Test
    void eitherATrackOrABaseCvIsEnough() {
        assertThat(OnboardingStatus.evaluate(new OnboardingStatus.Facts(true, true, 5, 1, 0, null), 5).ready()).isTrue();
        assertThat(OnboardingStatus.evaluate(new OnboardingStatus.Facts(true, true, 5, 0, 1, null), 5).ready()).isTrue();
        assertThat(OnboardingStatus.evaluate(new OnboardingStatus.Facts(true, true, 5, 0, 0, null), 5).missingSteps())
                .containsExactly("trackOrBaseCv");
    }

    @Test
    void remembersWhenItWasCompleted() {
        Instant at = Instant.parse("2026-12-16T10:00:00Z");
        OnboardingStatus status = OnboardingStatus.evaluate(new OnboardingStatus.Facts(true, true, 7, 1, 1, at), 5);
        assertThat(status.completed()).isTrue();
        assertThat(status.completedAt()).isEqualTo(at);
    }
}
