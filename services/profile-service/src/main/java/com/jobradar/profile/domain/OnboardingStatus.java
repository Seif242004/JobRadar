package com.jobradar.profile.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Which onboarding steps a user has done. A profile is ready for matching when it has a header,
 * enough confirmed bullets to embed meaningfully, search preferences, and at least one track or base
 * CV to tailor from.
 *
 * @param header           full name and email are set
 * @param bullets          at least {@code requiredBullets} active bullets
 * @param preferences      at least one target role
 * @param trackOrBaseCv    at least one track or base CV
 * @param activeBullets    how many active bullets the user has now
 * @param requiredBullets  the threshold for {@code bullets}
 * @param completedAt      when the user finished onboarding, or null
 */
public record OnboardingStatus(
        boolean header,
        boolean bullets,
        boolean preferences,
        boolean trackOrBaseCv,
        long activeBullets,
        int requiredBullets,
        Instant completedAt) {

    public static final int DEFAULT_REQUIRED_BULLETS = 5;

    /** Facts about one profile that onboarding is judged on. */
    public record Facts(boolean headerComplete, boolean hasSearchCriteria, long activeBullets, long tracks,
            long baseCvs, Instant completedAt) {}

    public static OnboardingStatus evaluate(Facts facts, int requiredBullets) {
        return new OnboardingStatus(
                facts.headerComplete(),
                facts.activeBullets() >= requiredBullets,
                facts.hasSearchCriteria(),
                facts.tracks() + facts.baseCvs() > 0,
                facts.activeBullets(),
                requiredBullets,
                facts.completedAt());
    }

    /** Every step is done, so the user may finish onboarding. */
    public boolean ready() {
        return header && bullets && preferences && trackOrBaseCv;
    }

    public boolean completed() {
        return completedAt != null;
    }

    /** Names of the steps still open, for error messages and the UI checklist. */
    public List<String> missingSteps() {
        List<String> missing = new ArrayList<>();
        if (!header) {
            missing.add("header");
        }
        if (!bullets) {
            missing.add("bullets");
        }
        if (!preferences) {
            missing.add("preferences");
        }
        if (!trackOrBaseCv) {
            missing.add("trackOrBaseCv");
        }
        return List.copyOf(missing);
    }
}
