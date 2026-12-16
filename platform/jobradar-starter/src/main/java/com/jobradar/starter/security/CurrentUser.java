package com.jobradar.starter.security;

import java.util.Set;
import java.util.UUID;

/**
 * The authenticated caller, taken from the verified access token. Controllers receive it as a method
 * parameter; a user ID never comes from the request body or path for the caller's own data.
 *
 * @param id    the JWT subject
 * @param email the {@code email} claim, when present
 * @param roles the {@code roles} claim, for example {@code USER} or {@code ADMIN}
 * @param token the raw bearer token, forwarded when this service calls another on the user's behalf
 */
public record CurrentUser(UUID id, String email, Set<String> roles, String token) {

    public boolean isAdmin() {
        return roles.contains("ADMIN");
    }

    @Override
    public String toString() {
        // Never log the token.
        return "CurrentUser[id=" + id + ", roles=" + roles + "]";
    }
}
