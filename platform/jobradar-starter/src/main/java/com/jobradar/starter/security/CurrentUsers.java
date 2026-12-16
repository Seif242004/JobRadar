package com.jobradar.starter.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Static access to the caller for code that is not a controller (for example HTTP client interceptors). */
public final class CurrentUsers {

    private CurrentUsers() {}

    /** The current user, or empty for anonymous requests and service-token calls. */
    public static Optional<CurrentUser> current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            return fromJwt(jwtAuth.getToken());
        }
        return Optional.empty();
    }

    /** Maps a verified JWT to a user; service tokens (subject is not a UUID) map to empty. */
    public static Optional<CurrentUser> fromJwt(Jwt jwt) {
        UUID id;
        try {
            id = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
        return Optional.of(new CurrentUser(id, jwt.getClaimAsString("email"), roles(jwt), jwt.getTokenValue()));
    }

    static Set<String> roles(Jwt jwt) {
        Object claim = jwt.getClaims().get("roles");
        Set<String> roles = new LinkedHashSet<>();
        if (claim instanceof Collection<?> values) {
            values.forEach(v -> roles.add(String.valueOf(v)));
        } else if (claim instanceof String single) {
            roles.add(single);
        }
        return Set.copyOf(roles);
    }
}
