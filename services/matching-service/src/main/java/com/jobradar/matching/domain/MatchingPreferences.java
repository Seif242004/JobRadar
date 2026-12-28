package com.jobradar.matching.domain;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * One user's search preferences, as profile-service publishes them (docs/v2/16-internal-apis.md).
 *
 * @param roles              roles the user wants, for example "Backend Engineer"
 * @param levels             INTERN, JUNIOR, ...; only entry levels make the profile entry-level only
 * @param cities             places that count as local, on top of Egypt's hubs
 * @param remote             accepted remote policies: REMOTE, HYBRID, ONSITE; empty means any
 * @param jobTypes           FULL_TIME, INTERNSHIP, PART_TIME, WORKING_STUDENT, CONTRACT; empty means any
 * @param maxPostingAgeDays  older postings are rejected; 0 means the v1 default of 7 days
 * @param excludeKeywords    a title containing one of these is rejected; {@code company:Acme} rejects that company
 * @param titleKeywords      when not empty, the title must contain one of these
 * @param maxYearsExperience most years a posting may ask for while entry-level only
 * @param timezone           IANA zone, used for "today" in the stats
 * @param fields             TECH, FINANCE, BUSINESS, MECHATRONICS; empty means TECH, as before fields existed
 * @param aiConsent          the user agreed that an AI model may read their CV lines; missing means no
 */
public record MatchingPreferences(
        List<String> roles,
        List<String> levels,
        List<String> cities,
        List<String> remote,
        List<String> jobTypes,
        int maxPostingAgeDays,
        List<String> excludeKeywords,
        List<String> titleKeywords,
        int maxYearsExperience,
        String timezone,
        List<String> fields,
        Boolean aiConsent) {

    /** v1's default age limit: postings older than a week are hidden. */
    public static final int DEFAULT_MAX_AGE_DAYS = 7;

    /** v1's default limit on years of experience for an entry-level profile. */
    public static final int DEFAULT_MAX_YEARS = 2;

    private static final Set<String> ENTRY_LEVELS =
            Set.of("INTERN", "INTERNSHIP", "STUDENT", "TRAINEE", "GRADUATE", "FRESH_GRAD", "ENTRY", "JUNIOR");

    public MatchingPreferences {
        roles = copy(roles);
        levels = copy(levels).stream().map(MatchingPreferences::upper).toList();
        cities = copy(cities);
        remote = copy(remote).stream().map(MatchingPreferences::upper).toList();
        jobTypes = copy(jobTypes).stream().map(MatchingPreferences::upper).toList();
        maxPostingAgeDays = maxPostingAgeDays <= 0 ? DEFAULT_MAX_AGE_DAYS : maxPostingAgeDays;
        excludeKeywords = copy(excludeKeywords);
        titleKeywords = copy(titleKeywords);
        maxYearsExperience = maxYearsExperience <= 0 ? DEFAULT_MAX_YEARS : maxYearsExperience;
        timezone = timezone == null || timezone.isBlank() ? "UTC" : timezone;
        fields = copy(fields).stream().map(MatchingPreferences::upper).toList();
        aiConsent = Boolean.TRUE.equals(aiConsent);
    }

    /** Preferences that name no field: tech. */
    public MatchingPreferences(List<String> roles, List<String> levels, List<String> cities, List<String> remote,
            List<String> jobTypes, int maxPostingAgeDays, List<String> excludeKeywords, List<String> titleKeywords,
            int maxYearsExperience, String timezone) {
        this(roles, levels, cities, remote, jobTypes, maxPostingAgeDays, excludeKeywords, titleKeywords,
                maxYearsExperience, timezone, List.of(), false);
    }

    /** Preferences of a user who has not agreed to the AI. */
    public MatchingPreferences(List<String> roles, List<String> levels, List<String> cities, List<String> remote,
            List<String> jobTypes, int maxPostingAgeDays, List<String> excludeKeywords, List<String> titleKeywords,
            int maxYearsExperience, String timezone, List<String> fields) {
        this(roles, levels, cities, remote, jobTypes, maxPostingAgeDays, excludeKeywords, titleKeywords,
                maxYearsExperience, timezone, fields, false);
    }

    /** The fields the user looks in; never empty. A name this version does not know is left out. */
    public Set<CareerField> careerFields() {
        EnumSet<CareerField> known = EnumSet.noneOf(CareerField.class);
        fields.stream().map(CareerField::parse).filter(Objects::nonNull).forEach(known::add);
        return known.isEmpty() ? EnumSet.of(CareerField.TECH) : known;
    }

    /** Preferences that accept anything (used before a profile has been read). */
    public static MatchingPreferences any() {
        return new MatchingPreferences(List.of(), List.of(), List.of(), List.of(), List.of(), 0,
                List.of(), List.of(), 0, null);
    }

    /** True when every level the user asked for is an early-career one (v1's {@code entryLevelOnly}). */
    public boolean entryLevelOnly() {
        return !levels.isEmpty() && ENTRY_LEVELS.containsAll(levels);
    }

    public boolean acceptsRemote() {
        return remote.isEmpty() || remote.contains("REMOTE");
    }

    /** Whether a known remote policy is one the user accepts; UNKNOWN or null never rejects. */
    public boolean acceptsPolicy(String policy) {
        String p = upper(policy);
        if (remote.isEmpty() || p.isEmpty() || p.equals("UNKNOWN")) {
            return true;
        }
        return remote.contains(p);
    }

    /** Whether these are {@code before} plus more excluded words: they can only take matches away. */
    public boolean onlyExcludesMoreThan(MatchingPreferences before) {
        return excludeKeywords.containsAll(before.excludeKeywords)
                && new MatchingPreferences(roles, levels, cities, remote, jobTypes, maxPostingAgeDays,
                        before.excludeKeywords, titleKeywords, maxYearsExperience, timezone, fields, aiConsent).equals(before);
    }

    private static List<String> copy(List<String> values) {
        return values == null ? List.of() : values.stream().filter(v -> v != null && !v.isBlank()).toList();
    }

    private static String upper(String value) {
        return value == null ? "" : value.strip().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }
}
