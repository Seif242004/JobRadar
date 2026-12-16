package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.Profile;
import java.util.Optional;
import java.util.UUID;

public interface ProfileRepository {

    Optional<Profile> findById(UUID userId);
}
