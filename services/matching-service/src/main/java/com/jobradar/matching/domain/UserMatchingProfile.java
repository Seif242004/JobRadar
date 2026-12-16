package com.jobradar.matching.domain;

import java.util.List;
import java.util.UUID;

/**
 * What matching keeps of a user: the projection of profile-service it scores against.
 *
 * @param watchlist company names the user follows
 */
public record UserMatchingProfile(UUID userId, MatchingPreferences preferences, List<Track> tracks, List<String> watchlist) {

    public UserMatchingProfile {
        preferences = preferences == null ? MatchingPreferences.any() : preferences;
        tracks = tracks == null ? List.of() : List.copyOf(tracks);
        watchlist = watchlist == null ? List.of() : List.copyOf(watchlist);
    }
}
