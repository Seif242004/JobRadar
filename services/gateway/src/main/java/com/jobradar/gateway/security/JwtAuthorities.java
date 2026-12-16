package com.jobradar.gateway.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Maps identity-service's claims to authorities the same way the servlet services do: every entry of
 * {@code roles} becomes {@code ROLE_<role>}, every word of {@code scope} becomes {@code SCOPE_<word>}.
 */
public final class JwtAuthorities implements Converter<Jwt, Collection<GrantedAuthority>> {

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        Object roles = jwt.getClaims().get("roles");
        if (roles instanceof Collection<?> values) {
            values.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .filter(role -> !role.isBlank())
                    .forEach(role -> authorities.add(new SimpleGrantedAuthority("ROLE_" + role)));
        }
        String scope = jwt.getClaimAsString("scope");
        if (scope != null) {
            for (String word : scope.trim().split("\\s+")) {
                if (!word.isBlank()) {
                    authorities.add(new SimpleGrantedAuthority("SCOPE_" + word));
                }
            }
        }
        return List.copyOf(authorities);
    }
}
