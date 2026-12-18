package com.jobradar.matching.application;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.domain.FitLevel;
import java.util.List;
import java.util.UUID;

/**
 * A match as the API shows it: the stored verdict plus the band, priority and age computed now.
 *
 * @param bestBullets the nearest bullets with their text; filled for the detail view only
 */
public record MatchView(StoredMatch stored, Band band, double priority, long ageMinutes, List<BulletView> bestBullets) {

    /** Top, good or possible match, from the fit score alone; how new it is is {@link #ageMinutes}. */
    public FitLevel fitLevel() {
        return FitLevel.of(stored.match().fitScore());
    }

    public record BulletView(UUID bulletId, String text, double similarity) {}
}
