package com.jobradar.matching.application.port;

import com.jobradar.matching.domain.MatchingPreferences;
import com.jobradar.matching.domain.Track;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** profile-service: the user's preferences, bullets, tracks and watchlist. */
public interface ProfileDirectory {

    /**
     * @throws DownstreamException when profile-service cannot answer
     */
    Optional<Profile> find(UUID userId);

    record Profile(UUID userId, MatchingPreferences preferences, List<Bullet> bullets, List<Track> tracks,
            List<String> watchlist) {}

    record Bullet(UUID id, String text, List<String> tags) {

        /** v1 rule: a bullet tagged "verify" is an unconfirmed claim and must not raise any fit. */
        public boolean unverified() {
            return tags != null && tags.stream().anyMatch(t -> t.equalsIgnoreCase("verify"));
        }
    }
}
