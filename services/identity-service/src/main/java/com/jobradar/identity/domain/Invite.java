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
 * A single-use invitation to create an account, optionally bound to one email address. JobRadar is
 * invite-only because every user costs LLM budget.
 */
@Entity
@Table(name = "invite")
public class Invite {

    public enum Status {
        PENDING,
        USED,
        EXPIRED
    }

    @Id
    private String code;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    /** When set, only this (normalized) address may redeem the code. */
    @Column
    private String email;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "used_by")
    private UUID usedBy;

    @Version
    private Long version;

    protected Invite() {
        // for JPA
    }

    private Invite(String code, UUID createdBy, String email, Instant createdAt, Instant expiresAt) {
        this.code = Objects.requireNonNull(code, "code");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        this.email = email == null || email.isBlank() ? null : EmailAddress.normalize(email);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("an invite must expire after it is created");
        }
    }

    public static Invite issue(String code, UUID createdBy, String email, Instant now, Instant expiresAt) {
        return new Invite(code, createdBy, email, now, expiresAt);
    }

    /** Throws {@link InviteNotRedeemableException} unless {@code candidateEmail} may use this code now. */
    public void ensureRedeemableBy(String candidateEmail, Instant now) {
        ensureUnusedAndUnexpired(now);
        if (email != null && !email.equals(EmailAddress.normalize(candidateEmail))) {
            throw new InviteNotRedeemableException(InviteNotRedeemableException.Reason.EMAIL_MISMATCH);
        }
    }

    /** Marks the code used by the new account; the caller has checked {@link #ensureRedeemableBy}. */
    public void redeem(UUID userId, Instant now) {
        ensureUnusedAndUnexpired(now);
        this.usedBy = Objects.requireNonNull(userId, "userId");
        this.usedAt = now;
    }

    private void ensureUnusedAndUnexpired(Instant now) {
        if (usedAt != null) {
            throw new InviteNotRedeemableException(InviteNotRedeemableException.Reason.ALREADY_USED);
        }
        if (!now.isBefore(expiresAt)) {
            throw new InviteNotRedeemableException(InviteNotRedeemableException.Reason.EXPIRED);
        }
    }

    public Status status(Instant now) {
        if (usedAt != null) {
            return Status.USED;
        }
        return now.isBefore(expiresAt) ? Status.PENDING : Status.EXPIRED;
    }

    public String code() {
        return code;
    }

    public UUID createdBy() {
        return createdBy;
    }

    public String email() {
        return email;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant usedAt() {
        return usedAt;
    }

    public UUID usedBy() {
        return usedBy;
    }
}
