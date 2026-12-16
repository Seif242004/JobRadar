package com.jobradar.application.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A user's linked Gmail account: the refresh token, encrypted, and the scope Google granted. */
@Entity
@Table(name = "gmail_link")
public class GmailLink {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    /** AES-GCM ciphertext; the key is only in the environment, never in this database. */
    @Column(name = "encrypted_refresh_token", nullable = false)
    private String encryptedRefreshToken;

    @Column(nullable = false)
    private String scope;

    @Column(name = "linked_at", nullable = false)
    private Instant linkedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected GmailLink() {}

    public GmailLink(UUID userId, String encryptedRefreshToken, String scope, Instant now) {
        this.userId = userId;
        this.encryptedRefreshToken = encryptedRefreshToken;
        this.scope = scope;
        this.linkedAt = now;
        this.updatedAt = now;
    }

    /** Linking again replaces the token (Google issues a new one per consent). */
    public void relink(String encryptedRefreshToken, String scope, Instant now) {
        this.encryptedRefreshToken = encryptedRefreshToken;
        this.scope = scope;
        this.linkedAt = now;
        this.updatedAt = now;
    }

    public UUID userId() {
        return userId;
    }

    public String encryptedRefreshToken() {
        return encryptedRefreshToken;
    }

    public String scope() {
        return scope;
    }

    public Instant linkedAt() {
        return linkedAt;
    }
}
