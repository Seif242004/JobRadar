package com.jobradar.identity.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.Role;
import com.jobradar.starter.JobRadarProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Component;

/**
 * Mints RS256 access tokens. Every service verifies them offline against the JWKS, so the claims are
 * the whole contract: {@code sub} (user id, or client id for service tokens), {@code email},
 * {@code name}, {@code roles} for users and {@code scope} for services, plus {@code iss}, {@code iat},
 * {@code exp}, {@code jti} and the {@code kid} header that says which published key verifies it.
 */
@Component
public class AccessTokenIssuer {

    private final SigningKeys signingKeys;
    private final Clock clock;
    private final String issuer;
    private final Duration userTokenTtl;
    private final Duration serviceTokenTtl;

    public AccessTokenIssuer(SigningKeys signingKeys, Clock clock, JobRadarProperties jobRadar,
            IdentityProperties identity) {
        this.signingKeys = signingKeys;
        this.clock = clock;
        this.issuer = jobRadar.security().issuer();
        this.userTokenTtl = identity.accessTokenTtl();
        this.serviceTokenTtl = identity.serviceTokenTtl();
    }

    public IssuedToken forUser(AppUser user) {
        List<String> roles = user.roles().stream().map(Role::name).toList();
        return sign(userTokenTtl, claims -> claims
                .subject(user.id().toString())
                .claim("email", user.email())
                .claim("name", user.displayName())
                .claim("roles", roles));
    }

    /** A client-credentials token: the client id as subject, scopes and no roles. */
    public IssuedToken forClient(String clientId, Collection<String> scopes) {
        return sign(serviceTokenTtl, claims -> claims
                .subject(clientId)
                .claim("scope", String.join(" ", scopes)));
    }

    private IssuedToken sign(Duration ttl, UnaryOperator<JWTClaimsSet.Builder> customizer) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(ttl);
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UuidV7.next(clock).toString());
        if (issuer != null && !issuer.isBlank()) {
            claims.issuer(issuer);
        }
        RSAKey key = signingKeys.activeKey();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(key.getKeyID())
                .type(JOSEObjectType.JWT)
                .build();
        SignedJWT jwt = new SignedJWT(header, customizer.apply(claims).build());
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot sign an access token with key " + key.getKeyID(), e);
        }
        return new IssuedToken(jwt.serialize(), expiresAt, ttl.toSeconds());
    }
}
