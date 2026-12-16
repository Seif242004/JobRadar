package com.jobradar.tailoring.domain.selection;

/**
 * The shape of a hand-written one-page CV, which {@link BulletBalancer} gives every selection.
 *
 * @param maxPerExperience most bullets one job gets
 * @param maxPerProject    most bullets one project gets
 * @param maxProjects      projects on one CV: the most relevant few; every job is kept
 */
public record CvShape(int maxPerExperience, int maxPerProject, int maxProjects) {

    public CvShape {
        if (maxPerExperience < 1 || maxPerProject < 1 || maxProjects < 0) {
            throw new IllegalArgumentException("inconsistent CV shape");
        }
    }

    /** v1's values, tuned on real one-page CVs. */
    public static CvShape defaults() {
        return new CvShape(3, 3, 4);
    }
}
