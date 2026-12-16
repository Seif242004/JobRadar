package com.jobradar.ingestion.domain;

import java.util.EnumMap;
import java.util.Map;

/**
 * How much each flag costs, and where "low trust" starts. Configured under
 * {@code jobradar.ingestion.trust}; the defaults are tuned so that one strong scam signal (paying
 * to apply) or two moderate ones push a posting below the threshold, while a single weak signal
 * (a confidential employer) does not.
 *
 * @param weights            penalty per flag, subtracted from 1.0
 * @param lowTrustBelow      a score under this is marked {@link TrustFlag#LOW_TRUST}
 * @param minDescriptionChars descriptions shorter than this are vague
 * @param unrealisticMonthlyUsd monthly pay (USD equivalent) that is implausible for a no-experience role
 */
public record TrustWeights(Map<TrustFlag, Double> weights, double lowTrustBelow, int minDescriptionChars,
        double unrealisticMonthlyUsd) {

    public TrustWeights {
        Map<TrustFlag, Double> merged = new EnumMap<>(TrustFlag.class);
        merged.putAll(defaultWeights());
        if (weights != null) {
            merged.putAll(weights);
        }
        weights = Map.copyOf(merged);
    }

    public static TrustWeights defaults() {
        return new TrustWeights(defaultWeights(), 0.4, 150, 3000);
    }

    static Map<TrustFlag, Double> defaultWeights() {
        Map<TrustFlag, Double> w = new EnumMap<>(TrustFlag.class);
        w.put(TrustFlag.PAY_TO_APPLY, 0.6);
        w.put(TrustFlag.MLM, 0.5);
        w.put(TrustFlag.CONTACT_ONLY_WHATSAPP_OR_TELEGRAM, 0.3);
        w.put(TrustFlag.FREE_EMAIL_DOMAIN_FOR_COMPANY, 0.25);
        w.put(TrustFlag.UNREALISTIC_PAY, 0.35);
        w.put(TrustFlag.NO_COMPANY, 0.2);
        w.put(TrustFlag.VAGUE_DESCRIPTION, 0.15);
        w.put(TrustFlag.SUSPICIOUS_URL, 0.35);
        w.put(TrustFlag.LOW_TRUST, 0.0);
        return w;
    }

    public double weight(TrustFlag flag) {
        return weights.getOrDefault(flag, 0.0);
    }
}
