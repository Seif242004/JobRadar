package com.jobradar.ingestion.domain;

import java.util.List;

/**
 * Result of trust scoring.
 *
 * @param score 1.0 for a posting with no warning signs, down to 0.0
 * @param flags the signals found, in {@link TrustFlag} order; includes {@link TrustFlag#LOW_TRUST} below the threshold
 */
public record TrustAssessment(double score, List<TrustFlag> flags) {

    public static final TrustAssessment CLEAN = new TrustAssessment(1.0, List.of());

    public TrustAssessment {
        flags = List.copyOf(flags);
    }

    public boolean lowTrust() {
        return flags.contains(TrustFlag.LOW_TRUST);
    }
}
