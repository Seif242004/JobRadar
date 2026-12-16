package com.jobradar.gateway.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Access tokens shaped like identity-service's, signed with a key the identity stub publishes. */
public final class TestTokens {

    public static final String ISSUER = "https://jobradar.test";

    private static final RSAKey PUBLISHED = generate("published-key");
    private static final RSAKey UNKNOWN = generate("unknown-key");

    private TestTokens() {}

    public static String user(String subject) {
        return sign(PUBLISHED, subject, List.of("USER"), ISSUER, Instant.now().plus(Duration.ofMinutes(15)));
    }

    public static String admin(String subject) {
        return sign(PUBLISHED, subject, List.of("USER", "ADMIN"), ISSUER, Instant.now().plus(Duration.ofMinutes(15)));
    }

    public static String expired(String subject) {
        return sign(PUBLISHED, subject, List.of("USER"), ISSUER, Instant.now().minus(Duration.ofMinutes(5)));
    }

    public static String fromOtherIssuer(String subject) {
        return sign(PUBLISHED, subject, List.of("USER"), "https://evil.example", Instant.now().plusSeconds(600));
    }

    public static String signedWithUnknownKey(String subject) {
        return sign(UNKNOWN, subject, List.of("USER", "ADMIN"), ISSUER, Instant.now().plusSeconds(600));
    }

    /** The JWKS document identity-service would serve. */
    public static String jwks() {
        return new JWKSet(PUBLISHED.toPublicJWK()).toString();
    }

    private static String sign(RSAKey key, String subject, List<String> roles, String issuer, Instant expiresAt) {
        Instant issuedAt = expiresAt.minus(Duration.ofMinutes(15));
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(subject)
                .claim("email", subject + "@jobradar.test")
                .claim("name", "Test " + subject)
                .claim("roles", roles)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UUID.randomUUID().toString())
                .build();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(key.getKeyID())
                .type(JOSEObjectType.JWT)
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return jwt.serialize();
    }

    private static RSAKey generate(String kid) {
        try {
            return new RSAKeyGenerator(2048).keyID(kid).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
