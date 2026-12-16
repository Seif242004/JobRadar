package com.jobradar.notification.application;

import com.jobradar.notification.application.port.PreferenceRepository;
import com.jobradar.notification.application.view.PreferencesView;
import com.jobradar.notification.domain.NotificationPreference;
import com.jobradar.notification.domain.PreferenceChanges;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads and changes a user's notification preferences, creating the defaults on first use. */
@Service
public class PreferencesService {

    private final PreferenceRepository preferences;
    private final Clock clock;

    public PreferencesService(PreferenceRepository preferences, Clock clock) {
        this.preferences = preferences;
        this.clock = clock;
    }

    /**
     * Get-or-create: events and requests can arrive before {@code user.registered}, and every rule
     * needs the defaults.
     *
     * @param accountEmail the account email when known (the JWT claim or the registration event)
     */
    @Transactional
    public NotificationPreference getOrCreate(UUID userId, String accountEmail) {
        NotificationPreference preference = preferences.findById(userId)
                .orElseGet(() -> preferences.save(NotificationPreference.defaults(userId, accountEmail, clock.instant())));
        preference.fillEmail(accountEmail, clock.instant());
        return preference;
    }

    @Transactional
    public PreferencesView view(UUID userId, String accountEmail) {
        return PreferencesView.of(getOrCreate(userId, accountEmail));
    }

    @Transactional
    public PreferencesView update(UUID userId, String accountEmail, PreferenceChanges changes) {
        NotificationPreference preference = getOrCreate(userId, accountEmail);
        preference.apply(changes, clock.instant());
        return PreferencesView.of(preferences.save(preference));
    }
}
