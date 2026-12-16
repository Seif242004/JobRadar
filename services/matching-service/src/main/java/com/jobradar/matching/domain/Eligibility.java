package com.jobradar.matching.domain;

/**
 * Result of the hard filters.
 *
 * @param reason one line: why the posting was rejected, or what made it pass
 */
public record Eligibility(boolean eligible, String reason) {

    public static Eligibility rejected(String reason) {
        return new Eligibility(false, reason);
    }

    public static Eligibility accepted(String reason) {
        return new Eligibility(true, reason);
    }
}
