package com.jobradar.application.application.port;

import java.util.Optional;
import java.util.UUID;

/** profile-service's {@code GET /internal/profiles/{userId}}, reduced to what applying needs. */
public interface ProfileDirectory {

    /**
     * @param dailyApplicationCap the user's cap, null when not set
     * @param timezone            IANA zone id from the preferences, null when not set
     */
    record ProfileFacts(String fullName, String email, Integer dailyApplicationCap, String timezone) {}

    /** Empty when the user has no profile yet; throws {@link DownstreamException} when profile cannot answer. */
    Optional<ProfileFacts> find(UUID userId);
}
