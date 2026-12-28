package com.jobradar.profile.api;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.profile.application.PreferencesPatch;
import com.jobradar.profile.domain.CareerField;
import com.jobradar.profile.domain.JobType;
import com.jobradar.profile.domain.Level;
import com.jobradar.profile.domain.PreferenceValues;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Search preferences. On {@code PUT} a missing field takes its default; on {@code PATCH} a missing
 * field keeps its current value.
 */
public record PreferencesRequest(
        @Size(max = 30) List<@NotBlank @Size(max = 100) String> roles,
        Set<Level> levels,
        @Size(max = 30) List<@NotBlank @Size(max = 100) String> cities,
        Set<RemotePolicy> remote,
        Set<JobType> jobTypes,
        @Min(1) @Max(365) Integer maxPostingAgeDays,
        @Size(max = 200) List<@NotBlank @Size(max = 120) String> excludeKeywords,
        @Size(min = 1, max = 64) String timezone,
        @Min(1) @Max(100) Integer dailyApplicationCap,
        Set<CareerField> fields,
        Boolean aiConsent) {

    PreferenceValues toValues() {
        return new PreferenceValues(roles, levels, cities, remote, jobTypes,
                Objects.requireNonNullElse(maxPostingAgeDays, PreferenceValues.DEFAULT_MAX_POSTING_AGE_DAYS),
                excludeKeywords, timezone,
                Objects.requireNonNullElse(dailyApplicationCap, PreferenceValues.DEFAULT_DAILY_APPLICATION_CAP), fields,
                Boolean.TRUE.equals(aiConsent));
    }

    PreferencesPatch toPatch() {
        return new PreferencesPatch(roles, levels, cities, remote, jobTypes, maxPostingAgeDays, excludeKeywords,
                timezone, dailyApplicationCap, fields, aiConsent);
    }
}
