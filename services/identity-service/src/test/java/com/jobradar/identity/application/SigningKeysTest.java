package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.KeyStatus;
import com.jobradar.identity.domain.SigningKey;
import com.jobradar.identity.infra.crypto.AesGcmKeyCipher;
import com.jobradar.identity.support.TestIdentity;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Key rotation and the JWKS (rotation period 30 days, retired-key grace 2 days in the test properties). */
class SigningKeysTest {

    private final TestIdentity identity = TestIdentity.create();

    @Test
    void startupCreatesExactlyOneActiveKey() {
        identity.rotation.ensureUsableActiveKey();
        assertThat(identity.keyRepository.all()).singleElement()
                .satisfies(key -> {
                    assertThat(key.status()).isEqualTo(KeyStatus.ACTIVE);
                    assertThat(key.algorithm()).isEqualTo("ES256");
                    assertThat(key.publicJwk()).doesNotContain("\"d\"");
                });
    }

    @Test
    void theJwksHoldsOnlyPublicParameters() {
        JWKSet jwks = identity.signingKeys.publicKeys();
        assertThat(jwks.getKeys()).singleElement().satisfies(jwk -> {
            assertThat(jwk.isPrivate()).isFalse();
            assertThat(jwk.getKeyID()).isEqualTo(identity.signingKeys.activeKey().getKeyID());
        });
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> json = (List<Map<String, Object>>) jwks.toJSONObject(true).get("keys");
        assertThat(json).singleElement().satisfies(key -> assertThat(key).doesNotContainKeys("d", "p", "q", "dp", "dq", "qi")
                .containsKeys("kty", "crv", "x", "y", "kid", "alg", "use"));
    }

    @Test
    void aStoredRsaKeyKeepsSigningUntilTheCheckReplacesItAndItsTokensStayValid() throws Exception {
        String ecKid = identity.signingKeys.activeKey().getKeyID();
        identity.keyRepository.deleteAll();
        RSAKey rsa = new RSAKeyGenerator(2048).keyID("rsa-1").generate();
        identity.keyRepository.save(SigningKey.activate("rsa-1", SigningKey.RS256, rsa.toPublicJWK().toJSONString(),
                identity.cipher.encrypt(rsa.toRSAPrivateKey().getEncoded(), "rsa-1"), identity.clock.instant()));
        identity.signingKeys.invalidate();

        // The start leaves it alone: the previous version may still be running and reads only RSA keys.
        identity.rotation.ensureUsableActiveKey();
        SignedJWT before = SignedJWT.parse(identity.issuer.forClient("job", List.of("internal")).value());
        assertThat(before.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        assertThat(before.verify(new RSASSAVerifier(rsa))).isTrue();

        assertThat(identity.rotation.rotateIfDue()).isTrue();

        SignedJWT after = SignedJWT.parse(identity.issuer.forClient("job", List.of("internal")).value());
        assertThat(after.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(after.getHeader().getKeyID()).isNotIn("rsa-1", ecKid);
        assertThat(identity.signingKeys.publicKeys().getKeys()).extracting(JWK::getKeyID)
                .contains("rsa-1", after.getHeader().getKeyID());
        assertThat(identity.rotation.rotateIfDue()).isFalse();
    }

    @Test
    void doesNotRotateBeforeTheRotationPeriod() {
        identity.clock.advance(Duration.ofDays(29));
        assertThat(identity.rotation.rotateIfDue()).isFalse();
        assertThat(identity.keyRepository.all()).hasSize(1);
    }

    @Test
    void rotationKeepsThePreviousKeyPublishedDuringTheGracePeriod() {
        String oldKid = identity.signingKeys.activeKey().getKeyID();
        identity.clock.advance(Duration.ofDays(30));

        assertThat(identity.rotation.rotateIfDue()).isTrue();

        String newKid = identity.signingKeys.activeKey().getKeyID();
        assertThat(newKid).isNotEqualTo(oldKid);
        assertThat(identity.signingKeys.publicKeys().getKeys()).extracting(JWK::getKeyID)
                .containsExactly(newKid, oldKid);
    }

    @Test
    void retiredKeysLeaveTheJwksAndTheDatabaseAfterTheGracePeriod() {
        String oldKid = identity.signingKeys.activeKey().getKeyID();
        identity.rotation.rotateNow();
        identity.clock.advance(Duration.ofDays(2).plusMinutes(1));
        identity.signingKeys.invalidate();

        assertThat(identity.signingKeys.publicKeys().getKeys()).extracting(JWK::getKeyID).doesNotContain(oldKid);

        identity.rotation.rotateIfDue();
        assertThat(identity.keyRepository.all()).extracting(SigningKey::kid).doesNotContain(oldKid);
    }

    @Test
    void anUndecryptableActiveKeyIsRetiredAndReplaced() {
        String oldKid = identity.signingKeys.activeKey().getKeyID();
        // A restart without JOBRADAR_KEY_ENCRYPTION_SECRET: the new boot has a different ephemeral key.
        AesGcmKeyCipher newBootCipher = AesGcmKeyCipher.fromSecret(null);
        SigningKeys keysAfterRestart = new SigningKeys(identity.keyRepository, newBootCipher, identity.properties,
                identity.clock);
        SigningKeyRotation rotationAfterRestart = new SigningKeyRotation(identity.keyRepository, keysAfterRestart,
                newBootCipher, identity.properties, identity.clock);

        rotationAfterRestart.ensureUsableActiveKey();

        assertThat(keysAfterRestart.activeKey().getKeyID()).isNotEqualTo(oldKid);
        // Tokens signed before the restart still verify: the old public key is still published.
        assertThat(keysAfterRestart.publicKeys().getKeys()).extracting(JWK::getKeyID).contains(oldKid);
    }

    @Test
    void anUnknownKidTriggersAReloadSoAnotherInstancesRotationIsSeen() {
        SigningKeys otherInstance = new SigningKeys(identity.keyRepository, identity.cipher, identity.properties,
                identity.clock);
        String before = otherInstance.activeKey().getKeyID();
        String rotated = identity.rotation.rotateNow();

        // The other instance still has the old key cached for up to a minute...
        assertThat(otherInstance.activeKey().getKeyID()).isEqualTo(before);
        // ...but the cache expires.
        identity.clock.advance(SigningKeys.CACHE_TTL);
        assertThat(otherInstance.activeKey().getKeyID()).isEqualTo(rotated);
    }

    @Test
    void aProcessThatDoesNotOwnTheKeysLeavesThemAndSignsWithAKeyInMemory() {
        String storedKid = identity.signingKeys.activeKey().getKeyID();
        // The refresh job: same database, a different key encryption secret.
        AesGcmKeyCipher otherCipher = AesGcmKeyCipher.fromSecret("another deployment's secret");
        IdentityProperties notOwner = notOwner();
        SigningKeys refreshJob = new SigningKeys(identity.keyRepository, otherCipher, notOwner, identity.clock);
        SigningKeyRotation refreshRotation = new SigningKeyRotation(identity.keyRepository, refreshJob, otherCipher,
                notOwner, identity.clock);

        refreshRotation.ensureUsableActiveKey();
        identity.clock.advance(Duration.ofDays(30));
        assertThat(refreshRotation.rotateIfDue()).isFalse();

        assertThat(identity.keyRepository.all()).singleElement()
                .satisfies(key -> assertThat(key.kid()).isEqualTo(storedKid));
        String localKid = refreshJob.activeKey().getKeyID();
        assertThat(localKid).startsWith("local-");
        assertThat(refreshJob.publicKeys().getKeys()).extracting(JWK::getKeyID).containsExactly(storedKid, localKid);
        // The site itself is untouched.
        identity.signingKeys.invalidate();
        assertThat(identity.signingKeys.activeKey().getKeyID()).isEqualTo(storedKid);
    }

    @Test
    void aRunningInstanceKeepsSigningWhenAnotherDeploymentReplacesTheKey() {
        String before = identity.signingKeys.activeKey().getKeyID();
        AesGcmKeyCipher otherCipher = AesGcmKeyCipher.fromSecret("another deployment's secret");
        SigningKeys other = new SigningKeys(identity.keyRepository, otherCipher, identity.properties, identity.clock);
        new SigningKeyRotation(identity.keyRepository, other, otherCipher, identity.properties, identity.clock)
                .ensureUsableActiveKey();

        identity.clock.advance(SigningKeys.CACHE_TTL);
        JWK signing = identity.signingKeys.activeKey();

        assertThat(signing.getKeyID()).startsWith("local-").isNotEqualTo(before);
        assertThat(identity.signingKeys.publicKeys().getKeys()).extracting(JWK::getKeyID)
                .contains(before, signing.getKeyID());
        // The same in-memory key is reused, not a new one per reload.
        identity.clock.advance(SigningKeys.CACHE_TTL);
        assertThat(identity.signingKeys.activeKey().getKeyID()).isEqualTo(signing.getKeyID());
    }

    private IdentityProperties notOwner() {
        IdentityProperties p = identity.properties;
        return new IdentityProperties(p.openRegistration(), p.accessTokenTtl(), p.refreshTokenTtl(),
                p.serviceTokenTtl(), p.inviteTtl(), p.passwordHashStrength(),
                new IdentityProperties.Keys(null, p.keys().rotationPeriod(), p.keys().retiredKeyGrace(), false),
                p.loginThrottle(), p.bootstrapAdmin(), p.serviceClients(), p.deletionReplay(), p.inviteCodes());
    }
}
