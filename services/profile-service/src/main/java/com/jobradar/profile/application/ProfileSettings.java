package com.jobradar.profile.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * Tunables of the profile service, under {@code jobradar.profile}.
 *
 * @param maxPdfSize                 largest CV upload accepted
 * @param suggestionMaxLength        a suggested bullet longer than this is flagged {@code LONGER_THAN_LIMIT}
 * @param onboardingRequiredBullets  active bullets needed before onboarding can complete
 * @param maxDraftsPerImport         cap on drafts one PDF or agent call may create, against runaway input
 */
@ConfigurationProperties("jobradar.profile")
public record ProfileSettings(
        DataSize maxPdfSize, int suggestionMaxLength, int onboardingRequiredBullets, int maxDraftsPerImport) {

    public ProfileSettings {
        maxPdfSize = maxPdfSize == null ? DataSize.ofMegabytes(5) : maxPdfSize;
        suggestionMaxLength = suggestionMaxLength <= 0 ? 220 : suggestionMaxLength;
        onboardingRequiredBullets = onboardingRequiredBullets <= 0 ? 5 : onboardingRequiredBullets;
        maxDraftsPerImport = maxDraftsPerImport <= 0 ? 200 : maxDraftsPerImport;
    }

    public static ProfileSettings defaults() {
        return new ProfileSettings(null, 0, 0, 0);
    }
}
