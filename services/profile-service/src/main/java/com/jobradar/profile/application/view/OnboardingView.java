package com.jobradar.profile.application.view;

import com.jobradar.profile.domain.OnboardingStatus;
import java.time.Instant;
import java.util.List;

/** The onboarding checklist the web app renders. */
public record OnboardingView(
        Steps steps,
        long activeBullets,
        int requiredBullets,
        List<String> missing,
        boolean ready,
        boolean completed,
        Instant completedAt) {

    public record Steps(boolean header, boolean bullets, boolean preferences, boolean trackOrBaseCv) {}

    public static OnboardingView of(OnboardingStatus s) {
        return new OnboardingView(new Steps(s.header(), s.bullets(), s.preferences(), s.trackOrBaseCv()),
                s.activeBullets(), s.requiredBullets(), s.missingSteps(), s.ready(), s.completed(), s.completedAt());
    }
}
