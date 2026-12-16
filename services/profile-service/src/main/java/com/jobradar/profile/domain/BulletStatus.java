package com.jobradar.profile.domain;

/**
 * Lifecycle of a bullet. Only {@link #ACTIVE} bullets leave this service: matching embeds them and
 * tailoring may put them on a CV. Drafts come from imports or the agent and wait for the user's
 * confirmation; archived bullets are kept for history but never used.
 */
public enum BulletStatus {
    DRAFT,
    ACTIVE,
    ARCHIVED
}
