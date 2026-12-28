package com.jobradar.profile.application;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.profile.domain.CareerField;
import com.jobradar.profile.domain.JobType;
import com.jobradar.profile.domain.Level;
import com.jobradar.profile.domain.PreferenceValues;
import java.util.List;
import java.util.Set;

/**
 * A partial update (JSON Merge Patch semantics for this flat object): a null field keeps the current
 * value; an empty list clears it.
 */
public record PreferencesPatch(
        List<String> roles,
        Set<Level> levels,
        List<String> cities,
        Set<RemotePolicy> remote,
        Set<JobType> jobTypes,
        Integer maxPostingAgeDays,
        List<String> excludeKeywords,
        String timezone,
        Integer dailyApplicationCap,
        Set<CareerField> fields,
        Boolean aiConsent) {

    public PreferenceValues applyTo(PreferenceValues current) {
        return new PreferenceValues(
                roles != null ? roles : current.roles(),
                levels != null ? levels : current.levels(),
                cities != null ? cities : current.cities(),
                remote != null ? remote : current.remote(),
                jobTypes != null ? jobTypes : current.jobTypes(),
                maxPostingAgeDays != null ? maxPostingAgeDays : current.maxPostingAgeDays(),
                excludeKeywords != null ? excludeKeywords : current.excludeKeywords(),
                timezone != null ? timezone : current.timezone(),
                dailyApplicationCap != null ? dailyApplicationCap : current.dailyApplicationCap(),
                fields != null ? fields : current.fields(),
                aiConsent != null ? aiConsent : current.aiConsent());
    }
}
