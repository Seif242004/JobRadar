package com.jobradar.identity.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.identity.application.port.KeyCipher;
import com.jobradar.identity.application.port.SigningKeyRepository;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.SigningKey;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Write side of the signing keys: makes sure one usable active key exists and replaces it when it
 * gets old. Rotating regularly limits how long a leaked key is useful; the retired key stays in the
 * JWKS for a grace period so tokens it signed keep verifying until they expire.
 *
 * <p>Keys are ES256 (P-256). An RSA signature took more CPU than everything else the free host does when
 * someone opens the app; an elliptic-curve one costs a small part of that. A key from before the switch
 * counts as due, so the hourly check replaces it: not the start itself, because during a deploy the old
 * version still runs for a moment and can only read RSA keys.
 *
 * <p>The active row is locked ({@code SELECT ... FOR UPDATE}) and a partial unique index allows only
 * one {@code ACTIVE} key, so several identity instances can run the schedule without minting two keys.
 */
@Service
public class SigningKeyRotation {

    private static final Logger log = LoggerFactory.getLogger(SigningKeyRotation.class);

    private final SigningKeyRepository repository;
    private final SigningKeys signingKeys;
    private final KeyCipher cipher;
    private final IdentityProperties.Keys settings;
    private final Clock clock;

    public SigningKeyRotation(SigningKeyRepository repository, SigningKeys signingKeys, KeyCipher cipher,
            IdentityProperties properties, Clock clock) {
        this.repository = repository;
        this.signingKeys = signingKeys;
        this.cipher = cipher;
        this.settings = properties.keys();
        this.clock = clock;
    }

    /**
     * Creates the first key, or replaces an active key whose private half can no longer be decrypted
     * (the encryption secret changed, or none is configured and this is a new boot).
     */
    @Transactional
    public void ensureUsableActiveKey() {
        if (!settings.ownsStoredKeys()) {
            log.info("this process does not own the stored signing keys; leaving them as they are");
            return;
        }
        Optional<SigningKey> active = repository.findActiveForUpdate();
        if (active.isEmpty()) {
            log.info("no signing key yet; generating the first one");
            activateNewKey(clock.instant());
        } else if (!signingKeys.canDecrypt(active.get())) {
            log.warn("active signing key {} cannot be decrypted with the current key encryption secret; retiring it "
                    + "and generating a new one (tokens it signed stay valid until they expire)", active.get().kid());
            replace(active.get(), clock.instant());
        }
    }

    /** Replaces the active key if it is older than the rotation period; also purges long-retired keys. */
    @Transactional
    public boolean rotateIfDue() {
        if (!settings.ownsStoredKeys()) {
            return false;
        }
        Instant now = clock.instant();
        int purged = repository.deleteRetiredBefore(now.minus(settings.retiredKeyGrace()));
        if (purged > 0) {
            log.info("deleted {} retired signing key(s) past the grace period", purged);
        }
        Optional<SigningKey> active = repository.findActiveForUpdate();
        if (active.isEmpty()) {
            activateNewKey(now);
            return true;
        }
        if (!active.get().isDueForRotation(now, settings.rotationPeriod())) {
            return false;
        }
        replace(active.get(), now);
        return true;
    }

    /** Rotates immediately, for example after a suspected key leak. */
    @Transactional
    public String rotateNow() {
        Instant now = clock.instant();
        return repository.findActiveForUpdate()
                .map(old -> replace(old, now))
                .orElseGet(() -> activateNewKey(now));
    }

    private String replace(SigningKey old, Instant now) {
        old.retire(now);
        repository.save(old);
        repository.flush(); // the retirement must hit the database before the new ACTIVE row
        String kid = activateNewKey(now);
        log.info("rotated signing key retired={} active={}", old.kid(), kid);
        return kid;
    }

    private String activateNewKey(Instant now) {
        ECKey key = generate(UuidV7.next(clock).toString());
        repository.save(SigningKeys.toStoredKey(key, cipher, now));
        invalidateAfterCommit();
        return key.getKeyID();
    }

    private void invalidateAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    signingKeys.invalidate();
                }
            });
        } else {
            signingKeys.invalidate();
        }
    }

    static ECKey generate(String kid) {
        try {
            return new ECKeyGenerator(Curve.P_256)
                    .keyID(kid)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.ES256)
                    .generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot generate a signing key", e);
        }
    }
}
