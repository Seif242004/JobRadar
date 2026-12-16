package com.jobradar.tailoring.application;

import java.util.UUID;

/**
 * Storage keys. Everything of one user lives under {@code cv/<userId>/}, which makes erasing a user
 * one prefix delete; the version ID in the name means a re-render never overwrites a PDF that an
 * application already attached.
 */
public final class CvKeys {

    private CvKeys() {}

    public static String pdf(UUID userId, UUID cvVersionId) {
        return userPrefix(userId) + cvVersionId + ".pdf";
    }

    public static String userPrefix(UUID userId) {
        return "cv/" + userId + "/";
    }
}
