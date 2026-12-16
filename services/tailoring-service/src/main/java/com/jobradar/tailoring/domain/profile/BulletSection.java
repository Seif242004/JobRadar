package com.jobradar.tailoring.domain.profile;

import java.util.Locale;

/** Where a bullet sits on a CV (profile-service's sections). */
public enum BulletSection {
    EXPERIENCE,
    PROJECT,
    EDUCATION,
    SKILL,
    AWARD,
    OTHER;

    /** Lenient: profile-service sends the enum name, older payloads a free-text label; unknown is {@link #OTHER}. */
    public static BulletSection fromLabel(String label) {
        if (label == null) {
            return OTHER;
        }
        String key = label.strip().toLowerCase(Locale.ROOT);
        if (key.startsWith("exp") || key.startsWith("work") || key.startsWith("intern")) {
            return EXPERIENCE;
        }
        if (key.startsWith("proj")) {
            return PROJECT;
        }
        if (key.startsWith("edu")) {
            return EDUCATION;
        }
        if (key.startsWith("skill") || key.startsWith("tech")) {
            return SKILL;
        }
        if (key.startsWith("award") || key.startsWith("honor") || key.startsWith("honour") || key.startsWith("cert")
                || key.startsWith("achiev")) {
            return AWARD;
        }
        return OTHER;
    }
}
