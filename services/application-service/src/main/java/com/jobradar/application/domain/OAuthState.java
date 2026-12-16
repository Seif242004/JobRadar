package com.jobradar.application.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A pending Google consent: the random {@code state} sent to Google comes back on the public callback
 * and is the only way that callback learns which user is linking. The PKCE code verifier is stored
 * encrypted; only its hash went to Google.
 */
@Entity
@Table(name = "gmail_oauth_state")
public class OAuthState {

    @Id
    private String state;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "encrypted_code_verifier", nullable = false)
    private String encryptedCodeVerifier;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected OAuthState() {}

    public OAuthState(String state, UUID userId, String encryptedCodeVerifier, Instant now, Instant expiresAt) {
        this.state = state;
        this.userId = userId;
        this.encryptedCodeVerifier = encryptedCodeVerifier;
        this.createdAt = now;
        this.expiresAt = expiresAt;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public String state() {
        return state;
    }

    public UUID userId() {
        return userId;
    }

    public String encryptedCodeVerifier() {
        return encryptedCodeVerifier;
    }

    public Instant expiresAt() {
        return expiresAt;
    }
}
