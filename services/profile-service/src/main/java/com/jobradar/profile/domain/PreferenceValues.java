package com.jobradar.profile.domain;

import com.jobradar.contracts.events.RemotePolicy;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The editable search preferences as one value. Empty lists mean "no restriction" (matching does not
 * filter on that dimension), which is why a freshly registered user still gets matches; no {@code fields} means tech.
 * Nothing of the CV goes to an AI model by itself unless {@code aiConsent} is true.
 */
public record PreferenceValues(
        List<String> roles,
        Set<Level> levels,
        List<String> cities,
        Set<RemotePolicy> remote,
        Set<JobType> jobTypes,
        int maxPostingAgeDays,
        List<String> excludeKeywords,
        String timezone,
        int dailyApplicationCap,
        Set<CareerField> fields,
        boolean aiConsent) {

    public static final int DEFAULT_MAX_POSTING_AGE_DAYS = 21;
    public static final String DEFAULT_TIMEZONE = "Africa/Cairo";
    public static final int DEFAULT_DAILY_APPLICATION_CAP = 10;

    public PreferenceValues {
        roles = Texts.cleanList(roles);
        levels = levels == null ? Set.of() : Set.copyOf(levels);
        cities = Texts.cleanList(cities);
        remote = remote == null ? Set.of() : Set.copyOf(remote);
        if (remote.contains(RemotePolicy.UNKNOWN)) {
            throw new IllegalArgumentException("UNKNOWN is not a remote preference");
        }
        jobTypes = jobTypes == null ? Set.of() : Set.copyOf(jobTypes);
        fields = fields == null ? Set.of() : Set.copyOf(fields);
        excludeKeywords = Texts.cleanList(excludeKeywords);
        if (maxPostingAgeDays < 1 || maxPostingAgeDays > 365) {
            throw new IllegalArgumentException("maxPostingAgeDays must be between 1 and 365");
        }
        if (dailyApplicationCap < 1 || dailyApplicationCap > 100) {
            throw new IllegalArgumentException("dailyApplicationCap must be between 1 and 100");
        }
        timezone = Objects.requireNonNullElse(timezone, DEFAULT_TIMEZONE);
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("unknown timezone " + timezone);
        }
    }

    public static PreferenceValues defaults() {
        return new PreferenceValues(List.of(), Set.of(), List.of(), Set.of(), Set.of(),
                DEFAULT_MAX_POSTING_AGE_DAYS, List.of(), DEFAULT_TIMEZONE, DEFAULT_DAILY_APPLICATION_CAP, Set.of(),
                false);
    }
}
