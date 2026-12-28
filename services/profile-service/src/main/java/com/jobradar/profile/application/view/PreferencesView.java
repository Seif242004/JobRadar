package com.jobradar.profile.application.view;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.profile.domain.CareerField;
import com.jobradar.profile.domain.JobType;
import com.jobradar.profile.domain.Level;
import com.jobradar.profile.domain.PreferenceValues;
import java.time.Instant;
import java.util.List;

public record PreferencesView(
        List<String> roles,
        List<Level> levels,
        List<String> cities,
        List<RemotePolicy> remote,
        List<JobType> jobTypes,
        int maxPostingAgeDays,
        List<String> excludeKeywords,
        String timezone,
        int dailyApplicationCap,
        Instant onboardingCompletedAt,
        List<CareerField> fields,
        boolean aiConsent) {

    public static PreferencesView of(PreferenceValues v, Instant onboardingCompletedAt) {
        return new PreferencesView(v.roles(), v.levels().stream().sorted().toList(), v.cities(),
                v.remote().stream().sorted().toList(), v.jobTypes().stream().sorted().toList(),
                v.maxPostingAgeDays(), v.excludeKeywords(), v.timezone(), v.dailyApplicationCap(),
                onboardingCompletedAt, v.fields().stream().sorted().toList(), v.aiConsent());
    }
}
