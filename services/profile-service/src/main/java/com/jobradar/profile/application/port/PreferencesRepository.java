package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.Preferences;
import java.util.Optional;
import java.util.UUID;

public interface PreferencesRepository {

    Optional<Preferences> findById(UUID userId);
}
