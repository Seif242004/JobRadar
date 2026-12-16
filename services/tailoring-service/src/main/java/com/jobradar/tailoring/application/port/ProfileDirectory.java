package com.jobradar.tailoring.application.port;

import com.jobradar.tailoring.domain.profile.Profile;
import java.util.Optional;
import java.util.UUID;

/** profile-service: the user's header, bullets, base CVs and tracks. */
public interface ProfileDirectory {

    /** Empty when the user has no profile; throws {@link DownstreamException} when the service fails. */
    Optional<Profile> find(UUID userId);
}
