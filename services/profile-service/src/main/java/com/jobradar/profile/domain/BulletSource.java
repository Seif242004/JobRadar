package com.jobradar.profile.domain;

/** How a bullet entered the profile; kept so the UI can show provenance and so imports stay idempotent. */
public enum BulletSource {
    MANUAL,
    SEED_IMPORT,
    PDF_IMPORT,
    AGENT
}
