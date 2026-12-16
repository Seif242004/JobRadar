package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.application.view.PreferencesView;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.Preferences;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PreferencesService {

    private final PreferencesRepository preferences;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final Clock clock;

    public PreferencesService(PreferencesRepository preferences, ProfileProvisioningService provisioning,
            ProfileChanges changes, Clock clock) {
        this.preferences = preferences;
        this.provisioning = provisioning;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional
    public PreferencesView replace(UUID userId, PreferenceValues values) {
        Preferences prefs = load(userId);
        return save(userId, prefs, values);
    }

    @Transactional
    public PreferencesView patch(UUID userId, PreferencesPatch patch) {
        Preferences prefs = load(userId);
        return save(userId, prefs, patch.applyTo(prefs.values()));
    }

    private PreferencesView save(UUID userId, Preferences prefs, PreferenceValues values) {
        if (!values.equals(prefs.values())) {
            prefs.apply(values, clock.instant());
            changes.record(userId, ProfileSection.PREFERENCES);
        }
        return PreferencesView.of(prefs.values(), prefs.onboardingCompletedAt());
    }

    private Preferences load(UUID userId) {
        provisioning.ensureProfile(userId);
        return preferences.findById(userId).orElseThrow(() -> new IllegalStateException("preferences missing for " + userId));
    }
}
