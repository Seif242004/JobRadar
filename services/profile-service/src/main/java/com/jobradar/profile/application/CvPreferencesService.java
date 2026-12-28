package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.CareerField;
import com.jobradar.profile.domain.CvPreferenceInference;
import com.jobradar.profile.domain.Education;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.Preferences;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Search preferences worked out from the CV: roles from its skills, levels and kinds of job from whether
 * its education is finished. {@link #suggest} only reads; {@link #fillEmpty} writes, and only into
 * preferences the user has left empty, so nothing they chose is ever replaced.
 */
@Service
public class CvPreferencesService {

    private final BulletRepository bullets;
    private final CvHeaderRepository headers;
    private final PreferencesRepository preferences;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final Clock clock;

    public CvPreferencesService(BulletRepository bullets, CvHeaderRepository headers,
            PreferencesRepository preferences, ProfileProvisioningService provisioning, ProfileChanges changes,
            Clock clock) {
        this.bullets = bullets;
        this.headers = headers;
        this.preferences = preferences;
        this.provisioning = provisioning;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public CvPreferenceInference.Result suggest(UUID userId) {
        List<String> texts = new ArrayList<>();
        List<String> education = new ArrayList<>();
        for (Bullet b : bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId)) {
            if (b.status() == BulletStatus.ARCHIVED) {
                continue;
            }
            if (b.section() == BulletSection.EDUCATION) {
                education.add(b.groupName());
                education.add(b.text());
            } else {
                texts.add(b.groupName());
                texts.add(b.text());
                texts.addAll(b.skills());
            }
        }
        headers.findById(userId).map(h -> h.values()).ifPresent(h -> addHeader(h, texts, education));
        texts.removeIf(Objects::isNull);
        education.removeIf(Objects::isNull);
        return CvPreferenceInference.infer(texts, education, LocalDate.now(clock));
    }

    /** What {@link #fillEmpty} changed: the names of the preferences it filled, empty when none. */
    public record Filled(List<String> fields, CvPreferenceInference.Result suggestion) {}

    @Transactional
    public Filled fillEmpty(UUID userId) {
        provisioning.ensureProfile(userId);
        CvPreferenceInference.Result s = suggest(userId);
        Preferences prefs = preferences.findById(userId)
                .orElseThrow(() -> new IllegalStateException("preferences missing for " + userId));
        PreferenceValues v = prefs.values();
        List<String> filled = new ArrayList<>();
        List<String> roles = v.roles();
        if (roles.isEmpty() && !s.roles().isEmpty()) {
            roles = s.roles();
            filled.add("roles");
        }
        var levels = v.levels();
        if (levels.isEmpty() && !s.levels().isEmpty()) {
            levels = s.levels();
            filled.add("levels");
        }
        var jobTypes = v.jobTypes();
        if (jobTypes.isEmpty() && !s.jobTypes().isEmpty()) {
            jobTypes = s.jobTypes();
            filled.add("jobTypes");
        }
        var fields = v.fields();
        // Only on a fresh account: someone who already looks for tech jobs is not moved to another field by a CV.
        if (fields.isEmpty() && prefs.onboardingCompletedAt() == null && !s.fields().isEmpty()
                && !s.fields().equals(Set.of(CareerField.TECH))) {
            fields = s.fields();
            filled.add("fields");
        }
        if (!filled.isEmpty()) {
            prefs.apply(new PreferenceValues(roles, levels, v.cities(), v.remote(), jobTypes, v.maxPostingAgeDays(),
                    v.excludeKeywords(), v.timezone(), v.dailyApplicationCap(), fields, v.aiConsent()), clock.instant());
            changes.record(userId, ProfileSection.PREFERENCES);
        }
        return new Filled(filled, s);
    }

    private static void addHeader(HeaderValues h, List<String> texts, List<String> education) {
        texts.add(h.headline());
        for (Education e : h.education()) {
            education.add(e.school());
            education.add(e.degree());
            education.add(e.start());
            education.add(e.end());
            education.add(e.details());
        }
    }
}
