package com.jobradar.identity.domain;

/**
 * Lifecycle of a signing key. Exactly one key is {@link #ACTIVE} and signs new tokens; a
 * {@link #RETIRED} key signs nothing but stays in the JWKS for a grace period, so tokens it signed
 * before a rotation keep verifying until they expire.
 */
public enum KeyStatus {
    ACTIVE,
    RETIRED
}
