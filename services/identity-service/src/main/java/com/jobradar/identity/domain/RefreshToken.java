package com.jobradar.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One refresh token of a login session. Only the SHA-256 of the opaque token is stored, so a database
 * leak does not hand out sessions.
 *
 * <p>Every refresh <em>rotates</em>: the presented token is marked {@code replaced_by} its successor
 * and a new one is issued in the same {@code family_id} (the login session). A token that was already
 * replaced and is presented again means two parties hold copies of it (one of them stole it), so the
 * whole family is revoked (OAuth 2.0 Security BCP, refresh token rotation with reuse detection).
 */
@Entity
@Table(name = "refresh_token")
public class RefreshToken {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "replaced_by")
    private UUID replacedBy;

    @Version
    private Long version;

    protected RefreshToken() {
        // for JPA
    }

    private RefreshToken(UUID id, UUID userId, UUID familyId, String tokenHash, Instant issuedAt, Instant expiresAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.familyId = Objects.requireNonNull(familyId, "familyId");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public static RefreshToken issue(UUID id, UUID userId, UUID familyId, String tokenHash, Instant now,
            Instant expiresAt) {
        return new RefreshToken(id, userId, familyId, tokenHash, now, expiresAt);
    }

    /** Already exchanged for a successor: presenting it again is a replay. */
    public boolean wasRotated() {
        return replacedBy != null;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    /** Usable for a refresh right now. */
    public boolean isActive(Instant now) {
        return !wasRotated() && !isRevoked() && !isExpired(now);
    }

    /** Records that this token was exchanged for {@code successor}; it can never be used again. */
    public void rotateTo(UUID successor, Instant now) {
        if (!isActive(now)) {
            throw new IllegalStateException("only an active refresh token can be rotated");
        }
        this.replacedBy = Objects.requireNonNull(successor, "successor");
        this.revokedAt = now;
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public UUID familyId() {
        return familyId;
    }

    public String tokenHash() {
        return tokenHash;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant revokedAt() {
        return revokedAt;
    }

    public UUID replacedBy() {
        return replacedBy;
    }
}
