package com.jobradar.application.domain;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.ApplicationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of the append-only history ({@code application_event}). Rows are only ever inserted; the
 * outcome analytics (response rate, interviews within N days) are computed from them.
 */
@Entity
@Table(name = "application_event")
public class HistoryEntry {

    @Id
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false)
    private ApplicationStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false)
    private ApplicationStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Actor actor;

    @Column(updatable = false)
    private String note;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected HistoryEntry() {}

    HistoryEntry(UUID applicationId, UUID userId, ApplicationStatus fromStatus, ApplicationStatus toStatus,
            Actor actor, String note, Instant occurredAt) {
        this.id = UuidV7.next();
        this.applicationId = applicationId;
        this.userId = userId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actor = actor;
        this.note = note;
        this.occurredAt = occurredAt;
    }

    /** The same step at another time, for an application written down later than it happened. */
    public HistoryEntry at(Instant when) {
        return new HistoryEntry(applicationId, userId, fromStatus, toStatus, actor, note, when);
    }

    public UUID id() {
        return id;
    }

    public UUID applicationId() {
        return applicationId;
    }

    public UUID userId() {
        return userId;
    }

    public ApplicationStatus fromStatus() {
        return fromStatus;
    }

    public ApplicationStatus toStatus() {
        return toStatus;
    }

    public Actor actor() {
        return actor;
    }

    public String note() {
        return note;
    }

    public Instant occurredAt() {
        return occurredAt;
    }
}
