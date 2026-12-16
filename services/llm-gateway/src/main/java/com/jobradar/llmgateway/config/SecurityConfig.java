package com.jobradar.llmgateway.config;

import java.util.ArrayList;
import java.util.Collection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * The gateway's own filter chain (the starter's backs off when this bean exists). Unlike other services, its
 * API is not under {@code /internal}: every {@code /v1/**} call needs a client-credentials token with scope
 * {@code internal}, except {@code GET /v1/usage}, which takes the end user's token and shows only their own
 * usage. Health, metrics and API docs stay public, as in every service.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    private static final String[] PUBLIC = {
        "/actuator/health/**", "/actuator/info", "/actuator/prometheus", "/v3/api-docs/**", "/swagger-ui/**",
        "/swagger-ui.html", "/error"
    };

    @Bean
    SecurityFilterChain llmGatewaySecurityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(PUBLIC).permitAll()
                        .requestMatchers(HttpMethod.GET, "/v1/usage").authenticated()
                        .requestMatchers("/v1/**", "/internal/**").hasAuthority("SCOPE_internal")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    /** Same mapping as the starter: {@code roles} claim to {@code ROLE_*}, {@code scope} claim to {@code SCOPE_*}. */
    static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> authorities = new ArrayList<>();
            Object roles = jwt.getClaims().get("roles");
            if (roles instanceof Collection<?> values) {
                values.forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
            } else if (roles instanceof String single) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + single));
            }
            String scope = jwt.getClaimAsString("scope");
            if (scope != null) {
                for (String s : scope.split(" ")) {
                    if (!s.isBlank()) {
                        authorities.add(new SimpleGrantedAuthority("SCOPE_" + s));
                    }
                }
            }
            return authorities;
        });
        return converter;
    }
}
