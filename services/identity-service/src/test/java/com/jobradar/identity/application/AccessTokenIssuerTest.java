package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.identity.config.LocalJwtDecoderConfigAccess;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.Role;
import com.jobradar.identity.support.MutableClock;
import com.jobradar.identity.support.TestIdentity;
import com.jobradar.starter.JobRadarProperties;
import com.jobradar.starter.security.VerifiedTokens;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class AccessTokenIssuerTest {

    private final TestIdentity identity = TestIdentity.create();
    private final AppUser user = AppUser.register(UUID.randomUUID(), "seif@example.com", "h", "Seif",
            Set.of(Role.USER, Role.ADMIN), identity.clock.instant());

    @Test
    void aNewTokenIsKnownInThisJvmExactlyAsADecoderWouldReadIt() {
        String token = identity.issuer.forUser(user).value();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(identity.signingKeys.jwkSource())
                .jwsAlgorithms(algorithms -> algorithms.addAll(VerifiedTokens.ALGORITHMS)).build();
        decoder.setJwtValidator(jwt -> OAuth2TokenValidatorResult.success());

        Jwt known = VerifiedTokens.trusting(TestIdentity.jobRadarProperties().security().jwksUri(),
                jwt -> OAuth2TokenValidatorResult.success(), identity.clock).find(token).orElseThrow();
        Jwt read = decoder.decode(token);

        assertThat(known.getClaims()).isEqualTo(read.getClaims());
        assertThat(known.getHeaders()).isEqualTo(read.getHeaders());
        assertThat(known.getExpiresAt()).isEqualTo(read.getExpiresAt());
        assertThat(known.getIssuedAt()).isEqualTo(read.getIssuedAt());
    }

    @Test
    void userTokensAreEs256WithTheDocumentedClaims() throws Exception {
        IssuedToken token = identity.issuer.forUser(user);
        SignedJWT jwt = SignedJWT.parse(token.value());

        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(jwt.getHeader().getKeyID()).isEqualTo(identity.signingKeys.activeKey().getKeyID());
        var claims = jwt.getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo(TestIdentity.ISSUER);
        assertThat(claims.getSubject()).isEqualTo(user.id().toString());
        assertThat(claims.getStringClaim("email")).isEqualTo("seif@example.com");
        assertThat(claims.getStringClaim("name")).isEqualTo("Seif");
        assertThat(claims.getStringListClaim("roles")).containsExactly("USER", "ADMIN");
        assertThat(claims.getJWTID()).isNotBlank();
        assertThat(claims.getExpirationTime().toInstant())
                .isEqualTo(identity.clock.instant().plus(Duration.ofMinutes(15)));
        assertThat(token.expiresInSeconds()).isEqualTo(900);
    }

    @Test
    void tokensVerifyAgainstThePublishedKey() throws Exception {
        SignedJWT jwt = SignedJWT.parse(identity.issuer.forUser(user).value());
        ECKey published = (ECKey) identity.signingKeys.publicKeys().getKeyByKeyId(jwt.getHeader().getKeyID());
        assertThat(jwt.verify(new ECDSAVerifier(published))).isTrue();
    }

    @Test
    void serviceTokensCarryTheClientAndScopeButNoRoles() throws Exception {
        IssuedToken token = identity.issuer.forClient("matching-service", List.of("internal"));
        var claims = SignedJWT.parse(token.value()).getJWTClaimsSet();
        assertThat(claims.getSubject()).isEqualTo("matching-service");
        assertThat(claims.getStringClaim("scope")).isEqualTo("internal");
        assertThat(claims.getClaim("roles")).isNull();
        assertThat(token.expiresInSeconds()).isEqualTo(600);
    }

    @Test
    void theLocalDecoderAcceptsOurTokensWithoutHttp() {
        JwtDecoder decoder = LocalJwtDecoderConfigAccess.decoder(identity.signingKeys, TestIdentity.jobRadarProperties(), identity.clock);
        Jwt jwt = decoder.decode(identity.issuer.forUser(user).value());
        assertThat(jwt.getSubject()).isEqualTo(user.id().toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("USER", "ADMIN");
    }

    @Test
    void theLocalDecoderStillAcceptsTokensSignedBeforeARotation() {
        JwtDecoder decoder = LocalJwtDecoderConfigAccess.decoder(identity.signingKeys, TestIdentity.jobRadarProperties(), identity.clock);
        String beforeRotation = identity.issuer.forUser(user).value();
        identity.rotation.rotateNow();
        assertThat(decoder.decode(beforeRotation).getSubject()).isEqualTo(user.id().toString());
    }

    @Test
    void theLocalDecoderRejectsAnotherIssuer() {
        var otherIssuer = new JobRadarProperties("x",
                new JobRadarProperties.Security(null, "https://evil.example", List.of(), true), null);
        JwtDecoder decoder = LocalJwtDecoderConfigAccess.decoder(identity.signingKeys, otherIssuer, identity.clock);
        String token = identity.issuer.forUser(user).value();
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void expiredTokensAreRejectedByTheDecoder() {
        // The decoder checks exp against the service clock, so it agrees with the issuer whatever the wall time is.
        TestIdentity past = new TestIdentity(new MutableClock(Instant.parse("2020-01-01T00:00:00Z")),
                TestIdentity.properties(false));
        AppUser pastUser = AppUser.register(UUID.randomUUID(), "old@example.com", "h", "Old", Set.of(), Instant.EPOCH);
        String token = past.issuer.forUser(pastUser).value();
        JwtDecoder decoder = LocalJwtDecoderConfigAccess.decoder(past.signingKeys, TestIdentity.jobRadarProperties(), past.clock);
        assertThat(decoder.decode(token).getSubject()).isEqualTo(pastUser.id().toString());

        past.clock.advance(Duration.ofMinutes(20)); // past the lifetime plus the validator's 60-second leeway

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtValidationException.class);
    }
}
