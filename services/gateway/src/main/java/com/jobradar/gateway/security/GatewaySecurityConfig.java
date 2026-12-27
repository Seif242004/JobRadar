package com.jobradar.gateway.security;

import com.jobradar.gateway.config.GatewayProperties;
import com.jobradar.gateway.routing.RouteTable;
import com.jobradar.starter.security.VerifiedTokens;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.HttpStatusServerEntryPoint;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.PathPatternParserServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import reactor.core.publisher.Mono;

/**
 * The gateway's edge check: a valid access token from identity-service (signature against its
 * JWKS, expiry, issuer) on every route except the public ones. Services check the token again; the
 * gateway's job is to turn anonymous and forged traffic away before it reaches them.
 *
 * <p>The token is forwarded unchanged. No session, no CSRF (no cookies), no form or basic login.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    static final String[] ALWAYS_PUBLIC = {"/actuator/health", "/actuator/health/**", "/actuator/info",
        "/actuator/prometheus"};

    /** Running an ingestion source on demand is an operator action (docs/v2/06-api-contracts.md). */
    static final String ADMIN_ONLY_SOURCE_RUN = "/api/sources/*/run";

    /** Pausing a source is an operator action too; ingestion-service checks the role again. */
    static final String ADMIN_ONLY_SOURCE_PAUSE = "/api/sources/*/paused";

    /** What each source brings is for operators. */
    static final String ADMIN_ONLY_SOURCE_STATS = "/api/sources/stats";

    /** The admin's own pages; identity-service checks the role again. */
    static final String ADMIN_ONLY_PAGES = "/api/admin/**";

    @Bean
    SecurityWebFilterChain gatewaySecurityFilterChain(ServerHttpSecurity http) {
        List<String> publicPaths = new ArrayList<>(List.of(ALWAYS_PUBLIC));
        publicPaths.addAll(List.of(RouteTable.publicPathPatterns()));
        HttpStatusServerEntryPoint unauthorized = new HttpStatusServerEntryPoint(HttpStatus.UNAUTHORIZED);
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .cors(cors -> {})
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers(publicPaths.toArray(String[]::new)).permitAll()
                        .pathMatchers(HttpMethod.POST, ADMIN_ONLY_SOURCE_RUN).hasRole("ADMIN")
                        .pathMatchers(HttpMethod.PUT, ADMIN_ONLY_SOURCE_PAUSE).hasRole("ADMIN")
                        .pathMatchers(HttpMethod.GET, ADMIN_ONLY_SOURCE_STATS).hasRole("ADMIN")
                        .pathMatchers(ADMIN_ONLY_PAGES).hasRole("ADMIN")
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .bearerTokenConverter(bearerTokenOutside(publicPaths))
                        .authenticationEntryPoint(unauthorized)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authenticationConverter())))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(unauthorized))
                .build();
    }

    @Bean
    ReactiveJwtDecoder reactiveJwtDecoder(GatewayProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                .withJwkSetUri(properties.jwksUri().toString())
                .jwsAlgorithms(algorithms -> algorithms.addAll(VerifiedTokens.ALGORITHMS))
                .build();
        OAuth2TokenValidator<Jwt> validator = properties.issuer() == null || properties.issuer().isBlank()
                ? JwtValidators.createDefault()
                : JwtValidators.createDefaultWithIssuer(properties.issuer());
        decoder.setJwtValidator(validator);
        VerifiedTokens verified = VerifiedTokens.trusting(properties.jwksUri(), validator, Clock.systemUTC());
        return token -> Mono.justOrEmpty(verified.find(token))
                .switchIfEmpty(Mono.defer(() -> decoder.decode(token)
                        .doOnNext(jwt -> verified.remember(token, jwt))));
    }

    static ReactiveJwtAuthenticationConverterAdapter authenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new JwtAuthorities());
        return new ReactiveJwtAuthenticationConverterAdapter(converter);
    }

    /**
     * Reads the bearer token only outside the public paths. A browser that still holds an expired
     * access token must be able to call {@code /api/auth/refresh}; validating that stale token there
     * would answer 401 to the very call that fixes it.
     */
    static ServerAuthenticationConverter bearerTokenOutside(List<String> publicPaths) {
        ServerWebExchangeMatcher publicMatcher = ServerWebExchangeMatchers.matchers(publicPaths.stream()
                .map(pattern -> (ServerWebExchangeMatcher) new PathPatternParserServerWebExchangeMatcher(pattern))
                .toArray(ServerWebExchangeMatcher[]::new));
        ServerBearerTokenAuthenticationConverter bearer = new ServerBearerTokenAuthenticationConverter();
        return exchange -> publicMatcher.matches(exchange)
                .flatMap(match -> match.isMatch() ? Mono.empty() : bearer.convert(exchange));
    }
}
