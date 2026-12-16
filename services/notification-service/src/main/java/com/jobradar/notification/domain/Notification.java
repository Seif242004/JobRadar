package com.jobradar.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One thing the user was told. The row is the in-app delivery: the bell and the list read it, and
 * the live stream pushes it to an open tab. External channels get their own delivery rows.
 */
@Entity
@Table(name = "notification")
public class Notification {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationKind kind;

    @Column(nullable = false)
    private String title;

    private String body;

    /** Path inside the web app, such as {@code /postings/<id>}; channels prefix the public URL. */
    private String link;

    @Column(name = "posting_id")
    private UUID postingId;

    /** Unique per user; makes "never notify twice for the same thing" a database guarantee. */
    @Column(name = "dedupe_key")
    private String dedupeKey;

    /** True when the notification was routed to at least one external channel and counts toward the cap. */
    @Column(nullable = false)
    private boolean pushed;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Notification() {}

    public static Notification create(UUID id, UUID userId, NotificationDraft draft, boolean pushed, Instant now) {
        Notification n = new Notification();
        n.id = id;
        n.userId = userId;
        n.kind = draft.kind();
        n.title = draft.title();
        n.body = draft.body();
        n.link = draft.link();
        n.postingId = draft.postingId();
        n.dedupeKey = draft.dedupeKey();
        n.pushed = pushed;
        n.createdAt = now;
        return n;
    }

    /** Idempotent: the first read time is kept. */
    public void markRead(Instant now) {
        if (readAt == null) {
            readAt = now;
        }
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public NotificationKind kind() {
        return kind;
    }

    public String title() {
        return title;
    }

    public String body() {
        return body;
    }

    public String link() {
        return link;
    }

    public UUID postingId() {
        return postingId;
    }

    public String dedupeKey() {
        return dedupeKey;
    }

    public boolean pushed() {
        return pushed;
    }

    public Instant readAt() {
        return readAt;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
