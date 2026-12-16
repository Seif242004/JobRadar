package com.jobradar.identity.application;

import java.time.Instant;

/** A signed access token and when it stops being accepted. */
public record IssuedToken(String value, Instant expiresAt, long expiresInSeconds) {

    @Override
    public String toString() {
        // Never print the token itself.
        return "IssuedToken[expiresAt=" + expiresAt + "]";
    }
}
