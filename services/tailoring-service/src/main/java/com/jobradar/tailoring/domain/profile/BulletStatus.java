package com.jobradar.tailoring.domain.profile;

import java.util.Locale;

/**
 * Lifecycle of a bullet in profile-service. Only {@link #ACTIVE} bullets (confirmed by the user) may
 * reach a CV; drafts and archived bullets never do.
 */
public enum BulletStatus {
    DRAFT,
    ACTIVE,
    ARCHIVED;

    /**
     * Fail-safe parse: a missing or unknown status is treated as {@link #DRAFT}, so a payload that
     * forgot the field can never smuggle an unconfirmed bullet onto a CV.
     */
    public static BulletStatus parse(String value) {
        if (value == null) {
            return DRAFT;
        }
        try {
            return valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return DRAFT;
        }
    }
}
