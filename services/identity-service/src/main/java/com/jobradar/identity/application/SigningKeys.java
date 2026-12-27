package com.jobradar.identity.application;

import com.jobradar.identity.application.port.KeyCipher;
import com.jobradar.identity.application.port.SigningKeyRepository;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.SigningKey;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Read side of the signing keys: the active private key (to sign) and the published public keys (the
 * JWKS, and identity's own token verification). Keys are cached for a minute, because every login
 * signs and every authenticated request verifies; after a rotation {@link #invalidate()} drops the
 * cache, and other instances pick the new key up within the minute (the old one is still published,
 * so nothing they sign or receive in the meantime is rejected).
 *
 * <p>When the active key cannot be decrypted here (another deployment sharing the database stored it
 * with a different secret), this process signs with a key held only in its own memory and publishes
 * its public half next to the stored ones. Its own gateway and services verify against this JWKS, so
 * logins and refreshes keep working instead of failing until the next restart.
 */
@Component
public class SigningKeys {

    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);

    static final Duration CACHE_TTL = Duration.ofMinutes(1);
    /** An unknown kid forces a reload at most this often, so forged tokens cannot hammer the database. */
    static final Duration FORCED_RELOAD_INTERVAL = Duration.ofSeconds(10);

    private final SigningKeyRepository repository;
    private final KeyCipher cipher;
    private final Clock clock;
    private final Duration retiredKeyGrace;
    private final boolean ownsStoredKeys;

    private volatile Snapshot snapshot;
    private volatile Instant lastForcedReload = Instant.EPOCH;
    /** This process's own key, made only when no stored key can sign here; never stored. */
    private JWK localKey;

    public SigningKeys(SigningKeyRepository repository, KeyCipher cipher, IdentityProperties properties, Clock clock) {
        this.repository = repository;
        this.cipher = cipher;
        this.clock = clock;
        this.retiredKeyGrace = properties.keys().retiredKeyGrace();
        this.ownsStoredKeys = properties.keys().ownsStoredKeys();
    }

    /** The private key new tokens are signed with. */
    public JWK activeKey() {
        JWK active = current().active();
        if (active == null) {
            throw new IllegalStateException("no active signing key; SigningKeyInitializer should have created one");
        }
        return active;
    }

    /** Public halves of the active key and of recently retired keys: the JWKS document. */
    public JWKSet publicKeys() {
        return current().published();
    }

    /** A Nimbus key source for verifying our own tokens without an HTTP round trip to ourselves. */
    public JWKSource<SecurityContext> jwkSource() {
        return (selector, context) -> {
            List<JWK> matches = selector.select(publicKeys());
            if (matches.isEmpty() && reloadAllowed()) {
                invalidate();
                matches = selector.select(publicKeys());
            }
            return matches;
        };
    }

    public void invalidate() {
        snapshot = null;
    }

    /** True when the stored private half can be decrypted with the current secret. */
    public boolean canDecrypt(SigningKey key) {
        try {
            toPrivateKey(key);
            return true;
        } catch (KeyCipher.KeyDecryptionException e) {
            return false;
        }
    }

    private Snapshot current() {
        Snapshot s = snapshot;
        if (s == null || !clock.instant().isBefore(s.loadedAt().plus(CACHE_TTL))) {
            s = load();
        }
        return s;
    }

    private synchronized Snapshot load() {
        Instant now = clock.instant();
        Snapshot s = snapshot;
        if (s != null && now.isBefore(s.loadedAt().plus(CACHE_TTL))) {
            return s; // another thread reloaded while we waited
        }
        List<SigningKey> keys = repository.findPublished(now.minus(retiredKeyGrace));
        List<JWK> published = new ArrayList<>();
        JWK active = null;
        String unreadableKid = null;
        for (SigningKey key : keys) {
            published.add(parsePublic(key));
            if (key.isActive()) {
                try {
                    active = toPrivateKey(key);
                } catch (KeyCipher.KeyDecryptionException e) {
                    unreadableKid = key.kid();
                }
            }
        }
        if (active == null && (unreadableKid != null || !ownsStoredKeys)) {
            if (localKey == null) {
                localKey = SigningKeyRotation.generate("local-" + UUID.randomUUID());
                log.warn("no stored signing key can be decrypted here (active={}); signing with key {} held in "
                        + "memory until restart. Set the same JOBRADAR_KEY_ENCRYPTION_SECRET wherever the "
                        + "database is shared to avoid this.", unreadableKid, localKey.getKeyID());
            }
            active = localKey;
        }
        if (localKey != null) {
            // Tokens it signed stay verifiable for the life of this process, even after a stored key
            // becomes readable again.
            published.add(localKey.toPublicJWK());
        }
        s = new Snapshot(active, new JWKSet(published), now);
        snapshot = s;
        return s;
    }

    private boolean reloadAllowed() {
        Instant now = clock.instant();
        if (now.isBefore(lastForcedReload.plus(FORCED_RELOAD_INTERVAL))) {
            return false;
        }
        lastForcedReload = now;
        return true;
    }

    private JWK toPrivateKey(SigningKey key) {
        byte[] pkcs8 = cipher.decrypt(key.privateKeyEncrypted(), key.kid());
        JWK publicKey = parsePublic(key);
        boolean ec = publicKey instanceof ECKey;
        try {
            PrivateKey privateKey = KeyFactory.getInstance(ec ? "EC" : "RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
            return ec
                    ? new ECKey.Builder(publicKey.toECKey()).privateKey(privateKey).build()
                    : new RSAKey.Builder(publicKey.toRSAKey()).privateKey(privateKey).build();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("stored private key of " + key.kid() + " is not a PKCS#8 key", e);
        }
    }

    static JWK parsePublic(SigningKey key) {
        try {
            return JWK.parse(key.publicJwk());
        } catch (ParseException e) {
            throw new IllegalStateException("stored public JWK of " + key.kid() + " is invalid", e);
        }
    }

    /** Encodes a freshly generated key for storage: public JWK JSON and encrypted PKCS#8 private key. */
    static SigningKey toStoredKey(ECKey key, KeyCipher cipher, Instant now) {
        try {
            String kid = key.getKeyID();
            byte[] pkcs8 = key.toECPrivateKey().getEncoded();
            return SigningKey.activate(kid, SigningKey.ES256, key.toPublicJWK().toJSONString(),
                    cipher.encrypt(pkcs8, kid), now);
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot export the generated key", e);
        }
    }

    private record Snapshot(JWK active, JWKSet published, Instant loadedAt) {}
}
