package com.jobradar.profile.domain;

import com.jobradar.contracts.events.RemotePolicy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A user's search preferences. Enum-valued lists are stored as {@code text[]} of enum names (readable
 * in psql, no lookup tables) and exposed as typed sets.
 */
@Entity
@Table(name = "preferences")
public class Preferences {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> roles = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> levels = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> cities = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "remote_policies", nullable = false)
    private List<String> remotePolicies = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "job_types", nullable = false)
    private List<String> jobTypes = new ArrayList<>();

    @Column(name = "max_posting_age_days", nullable = false)
    private int maxPostingAgeDays;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "exclude_keywords", nullable = false)
    private List<String> excludeKeywords = new ArrayList<>();

    @Column(nullable = false)
    private String timezone;

    @Column(name = "daily_application_cap", nullable = false)
    private int dailyApplicationCap;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> fields = new ArrayList<>();

    /** When the person agreed that an AI model may read their CV lines; null while they have not. */
    @Column(name = "ai_consent_at")
    private Instant aiConsentAt;

    @Column(name = "onboarding_completed_at")
    private Instant onboardingCompletedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Preferences() {}

    /**
     * Preferences in memory. Production rows are provisioned with SQL (see the profile store), which
     * gives the same initial state from the column defaults; this factory serves tests and tooling.
     */
    public static Preferences create(UUID userId, PreferenceValues values, Instant now) {
        Preferences prefs = new Preferences();
        prefs.userId = userId;
        prefs.apply(values, now);
        return prefs;
    }

    /** Replaces every editable field. */
    public void apply(PreferenceValues values, Instant now) {
        this.roles = new ArrayList<>(values.roles());
        this.levels = names(values.levels());
        this.cities = new ArrayList<>(values.cities());
        this.remotePolicies = names(values.remote());
        this.jobTypes = names(values.jobTypes());
        this.maxPostingAgeDays = values.maxPostingAgeDays();
        this.excludeKeywords = new ArrayList<>(values.excludeKeywords());
        this.timezone = values.timezone();
        this.dailyApplicationCap = values.dailyApplicationCap();
        this.fields = names(values.fields());
        // Agreeing again keeps the first date; taking it back clears it.
        this.aiConsentAt = !values.aiConsent() ? null : aiConsentAt == null ? now : aiConsentAt;
        this.updatedAt = now;
    }

    /** First completion wins; completing again keeps the original timestamp. */
    public void completeOnboarding(Instant now) {
        if (onboardingCompletedAt == null) {
            onboardingCompletedAt = now;
            updatedAt = now;
        }
    }

    public PreferenceValues values() {
        return new PreferenceValues(roles, enums(levels, Level::valueOf, Level.class),
                cities, enums(remotePolicies, RemotePolicy::valueOf, RemotePolicy.class),
                enums(jobTypes, JobType::valueOf, JobType.class),
                maxPostingAgeDays, excludeKeywords, timezone, dailyApplicationCap,
                enums(fields, CareerField::valueOf, CareerField.class), aiConsentAt != null);
    }

    /** The user has said what they are looking for; used by onboarding. */
    public boolean hasSearchCriteria() {
        return !roles.isEmpty();
    }

    public UUID userId() {
        return userId;
    }

    public Instant onboardingCompletedAt() {
        return onboardingCompletedAt;
    }

    private static <E extends Enum<E>> List<String> names(Set<E> values) {
        // Sorted by ordinal so the stored array is stable and diffs stay quiet.
        return values.stream().sorted().map(Enum::name).collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
    }

    private static <E extends Enum<E>> Set<E> enums(List<String> names, Function<String, E> parse, Class<E> type) {
        EnumSet<E> set = EnumSet.noneOf(type);
        names.forEach(n -> set.add(parse.apply(n)));
        return set;
    }
}
