package com.jobradar.profile.domain;

import java.util.Locale;

/** Where a bullet sits on a CV. */
public enum BulletSection {
    EXPERIENCE,
    PROJECT,
    EDUCATION,
    SKILL,
    AWARD,
    OTHER;

    /**
     * Lenient mapping from the free-text section names used in v1 seed files ({@code experience},
     * {@code projects}, {@code skill}) to a section; anything unknown lands in {@link #OTHER}.
     */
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
        if (key.startsWith("award") || key.startsWith("honor") || key.startsWith("honour")
                || key.startsWith("cert") || key.startsWith("achiev")) {
            return AWARD;
        }
        return OTHER;
    }
}
