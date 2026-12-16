package com.jobradar.matching.domain;

import static com.jobradar.matching.domain.Words.containsWord;
import static com.jobradar.matching.domain.Words.lower;

import java.util.List;
import java.util.Optional;

/**
 * Picks the user's track a posting belongs to, so tailoring starts from that track's base CV. A role
 * named in the title counts most; keywords count in the title and, less, in the description.
 */
public final class TrackMatcher {

    static final int ROLE_IN_TITLE = 3;
    static final int KEYWORD_IN_TITLE = 2;
    static final int KEYWORD_IN_DESCRIPTION = 1;

    private TrackMatcher() {}

    /** The best-scoring track; empty when no track's roles or keywords appear at all. Ties keep the user's order. */
    public static Optional<Track> bestTrack(List<Track> tracks, PostingSnapshot posting) {
        String title = lower(posting.title());
        String description = lower(posting.description());
        Track best = null;
        int bestScore = 0;
        for (Track track : tracks) {
            int score = score(track, title, description);
            if (score > bestScore) {
                best = track;
                bestScore = score;
            }
        }
        return Optional.ofNullable(best);
    }

    static int score(Track track, String lowerTitle, String lowerDescription) {
        int score = 0;
        for (String role : track.roles()) {
            if (containsWord(lowerTitle, role)) {
                score += ROLE_IN_TITLE;
            }
        }
        for (String keyword : track.keywords()) {
            if (containsWord(lowerTitle, keyword)) {
                score += KEYWORD_IN_TITLE;
            } else if (containsWord(lowerDescription, keyword)) {
                score += KEYWORD_IN_DESCRIPTION;
            }
        }
        return score;
    }
}
