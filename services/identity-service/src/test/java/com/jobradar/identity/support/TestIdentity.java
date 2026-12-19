package com.jobradar.identity.support;

import com.jobradar.identity.application.AccessTokenIssuer;
import com.jobradar.identity.application.SigningKeyRotation;
import com.jobradar.identity.application.SigningKeys;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.infra.crypto.AesGcmKeyCipher;
import com.jobradar.starter.JobRadarProperties;
import java.net.URI;
import java.time.Duration;
import java.util.List;

/** Wires the token machinery of identity-service with in-memory stores, for plain unit tests. */
public final class TestIdentity {

    public static final String ISSUER = "https://jobradar.test";

    public final MutableClock clock;
    public final IdentityProperties properties;
    public final InMemorySigningKeyRepository keyRepository = new InMemorySigningKeyRepository();
    public final AesGcmKeyCipher cipher = AesGcmKeyCipher.fromSecret(null);
    public final SigningKeys signingKeys;
    public final SigningKeyRotation rotation;
    public final AccessTokenIssuer issuer;

    public TestIdentity(MutableClock clock, IdentityProperties properties) {
        this.clock = clock;
        this.properties = properties;
        this.signingKeys = new SigningKeys(keyRepository, cipher, properties, clock);
        this.rotation = new SigningKeyRotation(keyRepository, signingKeys, cipher, properties, clock);
        this.issuer = new AccessTokenIssuer(signingKeys, clock, jobRadarProperties(), properties);
        rotation.ensureUsableActiveKey();
    }

    public static TestIdentity create() {
        return new TestIdentity(MutableClock.at("2026-12-16T10:00:00Z"), properties(false));
    }

    public static IdentityProperties properties(boolean openRegistration) {
        return properties(openRegistration, List.of());
    }

    public static IdentityProperties properties(boolean openRegistration,
            List<IdentityProperties.ServiceClient> clients) {
        return new IdentityProperties(openRegistration, Duration.ofMinutes(15), Duration.ofDays(30),
                Duration.ofMinutes(10), Duration.ofDays(7), 4,
                new IdentityProperties.Keys(null, Duration.ofDays(30), Duration.ofDays(2), true),
                new IdentityProperties.LoginThrottle(3, 10, Duration.ofMinutes(15), Duration.ofMinutes(15)),
                null, clients, null, List.of());
    }

    public static JobRadarProperties jobRadarProperties() {
        return new JobRadarProperties("identity-service",
                new JobRadarProperties.Security(URI.create("http://localhost/jwks"), ISSUER, List.of(), true), null);
    }
}
