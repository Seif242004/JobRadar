package com.jobradar.tailoring.domain;

/** Why a CV version exists: a strong match ({@code match.scored}) or the user's request. */
public enum TailorTrigger {
    AUTO,
    ON_DEMAND
}
