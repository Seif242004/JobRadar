package com.jobradar.identity.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.Role;
import com.jobradar.starter.JobRadarProperties;
import com.jobradar.starter.security.VerifiedTokens;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;
import org.springframework.stereotype.Component;

/**
 * Mints access tokens, ES256 or RS256 as the active key says. Every service verifies them offline against the JWKS, so the claims are
 * the whole contract: {@code sub} (user id, or client id for service tokens), {@code email},
 * {@code name}, {@code roles} for users and {@code scope} for services, plus {@code iss}, {@code iat},
 * {@code exp}, {@code jti} and the {@code kid} header that says which published key verifies it.
 */
@Component
public class AccessTokenIssuer {

    private final SigningKeys signingKeys;
    private final Clock clock;
    private final String issuer;
    private final VerifiedTokens verified;
    private final Duration userTokenTtl;
    private final Duration serviceTokenTtl;

    public AccessTokenIssuer(SigningKeys signingKeys, Clock clock, JobRadarProperties jobRadar,
            IdentityProperties identity) {
        this.signingKeys = signingKeys;
        this.clock = clock;
        this.issuer = jobRadar.security().issuer();
        this.verified = VerifiedTokens.trusting(
                Objects.requireNonNullElse(jobRadar.security().jwksUri(), this), new JwtTimestampValidator(), clock);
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
        // Whole seconds, as the token carries them.
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = now.plus(ttl);
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UuidV7.next(clock).toString());
        if (issuer != null && !issuer.isBlank()) {
            claims.issuer(issuer);
        }
        JWK key = signingKeys.activeKey();
        JWSHeader header = new JWSHeader.Builder(key instanceof ECKey ? JWSAlgorithm.ES256 : JWSAlgorithm.RS256)
                .keyID(key.getKeyID())
                .type(JOSEObjectType.JWT)
                .build();
        SignedJWT jwt = new SignedJWT(header, customizer.apply(claims).build());
        try {
            jwt.sign(key instanceof ECKey ec ? new ECDSASigner(ec) : new RSASSASigner(key.toRSAKey()));
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot sign an access token with key " + key.getKeyID(), e);
        }
        String token = jwt.serialize();
        remember(token, header, jwt, now, expiresAt);
        return new IssuedToken(token, expiresAt, ttl.toSeconds());
    }

    /** Whoever runs in this JVM (all of JobRadar lite) needs not check a signature that was just made here. */
    private void remember(String token, JWSHeader header, SignedJWT jwt, Instant now, Instant expiresAt) {
        try {
            verified.remember(token, new Jwt(token, now, expiresAt, header.toJSONObject(),
                    MappedJwtClaimSetConverter.withDefaults(Map.of()).convert(jwt.getJWTClaimsSet().getClaims())));
        } catch (ParseException e) {
            throw new IllegalStateException("cannot read back the claims of a new token", e);
        }
    }
}
