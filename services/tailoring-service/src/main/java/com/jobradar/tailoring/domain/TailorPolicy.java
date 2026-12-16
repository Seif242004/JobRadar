package com.jobradar.tailoring.domain;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.MatchScored;

/**
 * Which scored matches get a CV without the user asking (docs/v2/03-services.md): every eligible
 * {@code HOT} match, and an eligible {@code WARM} match with a fit of at least {@code minWarmFit}.
 * A HOT match may have no fit yet (no embeddings); freshness alone earns it a CV.
 */
public record TailorPolicy(double minWarmFit) {

    public boolean shouldTailor(MatchScored match) {
        if (!match.eligible() || match.band() == null) {
            return false;
        }
        return match.band() == Band.HOT
                || (match.band() == Band.WARM && match.fitScore() != null && match.fitScore() >= minWarmFit);
    }
}
