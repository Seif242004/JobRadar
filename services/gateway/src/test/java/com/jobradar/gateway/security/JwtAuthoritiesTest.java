package com.jobradar.gateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class JwtAuthoritiesTest {

    private final JwtAuthorities authorities = new JwtAuthorities();

    @Test
    void mapsRolesToRoleAuthorities() {
        Jwt jwt = jwt().claim("roles", List.of("USER", "ADMIN", " ")).build();

        assertThat(authorities.convert(jwt)).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void mapsScopeWordsToScopeAuthorities() {
        Jwt jwt = jwt().claim("scope", "internal  read").build();

        assertThat(authorities.convert(jwt)).extracting(GrantedAuthority::getAuthority)
                .containsExactly("SCOPE_internal", "SCOPE_read");
    }

    @Test
    void ignoresMalformedRoleClaims() {
        Jwt jwt = jwt().claim("roles", "ADMIN").build();

        assertThat(authorities.convert(jwt)).isEmpty();
    }

    private static Jwt.Builder jwt() {
        return Jwt.withTokenValue("t").header("alg", "RS256").subject("s")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
    }
}
