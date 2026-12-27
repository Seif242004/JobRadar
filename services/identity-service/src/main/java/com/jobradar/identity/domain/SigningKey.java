package com.jobradar.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * An access-token signing key pair: ES256, or RS256 for keys made before the switch. The public half is stored as a JWK (it is published anyway); the private half is
 * stored only encrypted (AES-GCM, see {@code AesGcmKeyCipher}), so a database dump alone cannot mint
 * tokens.
 */
@Entity
@Table(name = "signing_key")
public class SigningKey {

    public static final String RS256 = "RS256";
    public static final String ES256 = "ES256";

    @Id
    private String kid;

    @Column(nullable = false)
    private String algorithm;

    @Column(name = "public_jwk", nullable = false)
    private String publicJwk;

    /** Base64 of {@code iv || ciphertext || tag}; the kid is the associated data. */
    @Column(name = "private_key_enc", nullable = false)
    private String privateKeyEncrypted;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private KeyStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "retired_at")
    private Instant retiredAt;

    @Version
    private Long version;

    protected SigningKey() {
        // for JPA
    }

    private SigningKey(String kid, String algorithm, String publicJwk, String privateKeyEncrypted, Instant createdAt) {
        this.kid = Objects.requireNonNull(kid, "kid");
        this.algorithm = Objects.requireNonNull(algorithm, "algorithm");
        this.publicJwk = Objects.requireNonNull(publicJwk, "publicJwk");
        this.privateKeyEncrypted = Objects.requireNonNull(privateKeyEncrypted, "privateKeyEncrypted");
        this.status = KeyStatus.ACTIVE;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /** A new key, active from {@code now}. */
    public static SigningKey activate(String kid, String algorithm, String publicJwk, String privateKeyEncrypted,
            Instant now) {
        return new SigningKey(kid, algorithm, publicJwk, privateKeyEncrypted, now);
    }

    public void retire(Instant now) {
        if (status == KeyStatus.RETIRED) {
            return;
        }
        this.status = KeyStatus.RETIRED;
        this.retiredAt = now;
    }

    public boolean isActive() {
        return status == KeyStatus.ACTIVE;
    }

    /** An active key older than the rotation period, or still an RSA one, should be replaced. */
    public boolean isDueForRotation(Instant now, Duration rotationPeriod) {
        return isActive() && (!ES256.equals(algorithm) || !now.isBefore(createdAt.plus(rotationPeriod)));
    }

    /** Still listed in the JWKS: active, or retired less than {@code grace} ago. */
    public boolean isPublished(Instant now, Duration grace) {
        return isActive() || (retiredAt != null && now.isBefore(retiredAt.plus(grace)));
    }

    public String kid() {
        return kid;
    }

    public String algorithm() {
        return algorithm;
    }

    public String publicJwk() {
        return publicJwk;
    }

    public String privateKeyEncrypted() {
        return privateKeyEncrypted;
    }

    public KeyStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant retiredAt() {
        return retiredAt;
    }
}
