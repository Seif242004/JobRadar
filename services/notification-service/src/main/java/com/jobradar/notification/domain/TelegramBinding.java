package com.jobradar.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A one-time code that links a Telegram chat to an account. The user opens
 * {@code t.me/<bot>?start=<code>}; Telegram sends {@code /start <code>} from their chat, which proves
 * the chat belongs to whoever holds the code. Only the SHA-256 of the code is stored, so a database
 * leak cannot be used to bind someone else's chat.
 */
@Entity
@Table(name = "telegram_binding")
public class TelegramBinding {

    public enum Status { PENDING, BOUND, EXPIRED }

    @Id
    @Column(name = "code_hash")
    private String codeHash;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "bound_at")
    private Instant boundAt;

    @Column(name = "subscription_id")
    private UUID subscriptionId;

    protected TelegramBinding() {}

    public static TelegramBinding start(String codeHash, UUID userId, Instant now, Instant expiresAt) {
        TelegramBinding b = new TelegramBinding();
        b.codeHash = codeHash;
        b.userId = userId;
        b.createdAt = now;
        b.expiresAt = expiresAt;
        return b;
    }

    public Status status(Instant now) {
        if (boundAt != null) {
            return Status.BOUND;
        }
        return now.isBefore(expiresAt) ? Status.PENDING : Status.EXPIRED;
    }

    /** Uses the code; a second use or a late one is refused. */
    public void bind(UUID subscription, Instant now) {
        if (status(now) != Status.PENDING) {
            throw new IllegalStateException("binding code already used or expired");
        }
        this.subscriptionId = subscription;
        this.boundAt = now;
    }

    public String codeHash() {
        return codeHash;
    }

    public UUID userId() {
        return userId;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public UUID subscriptionId() {
        return subscriptionId;
    }
}
