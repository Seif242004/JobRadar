package com.jobradar.tailoring.domain.selection;

/**
 * Sanity limits on a selection. These are not taste (the {@link BulletBalancer} shapes the CV); they
 * reject output that cannot be a sensible one-page CV, so a confused model is retried or replaced.
 *
 * @param minBullets   fewest bullets (or every selectable bullet when the profile has fewer)
 * @param maxBullets   most bullets; more never fits on a page
 * @param maxPerGroup  most bullets from one job or project
 * @param maxSkillRows most skill rows
 */
public record SelectionLimits(int minBullets, int maxBullets, int maxPerGroup, int maxSkillRows) {

    public SelectionLimits {
        if (minBullets < 1 || maxBullets < minBullets || maxPerGroup < 1 || maxSkillRows < 0) {
            throw new IllegalArgumentException("inconsistent selection limits");
        }
    }

    public static SelectionLimits defaults() {
        return new SelectionLimits(3, 40, 6, 8);
    }
}
