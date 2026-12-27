package com.jobradar.application.domain;

import com.jobradar.contracts.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** A reminder to follow up on an application that is still waiting for an answer. */
@Entity
@Table(name = "follow_up")
public class FollowUp {

    @Id
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FollowUpStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FollowUp() {}

    private FollowUp(UUID applicationId, UUID userId, Instant dueAt, Instant now) {
        this.id = UuidV7.next();
        this.applicationId = applicationId;
        this.userId = userId;
        this.dueAt = dueAt;
        this.status = FollowUpStatus.SCHEDULED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Scheduled {@code after} the moment the application reached the employer. */
    public static FollowUp after(Application application, Duration after, Instant now) {
        return new FollowUp(application.id(), application.userId(), application.sentAt().plus(after), now);
    }

    /** The next one, after the user followed up and still nobody answered. */
    public static FollowUp next(Application application, Instant dueAt, Instant now) {
        return new FollowUp(application.id(), application.userId(), dueAt, now);
    }

    /** The application went out on another day, so its reminder moves with it. */
    public void reschedule(Instant due, Instant now) {
        if (isOpen()) {
            dueAt = due;
            status = FollowUpStatus.SCHEDULED;
            updatedAt = now;
        }
    }

    /** Its time has come: the user is reminded until they act or an answer makes it moot. */
    public void markDue(Instant now) {
        if (status == FollowUpStatus.SCHEDULED && !now.isBefore(dueAt)) {
            status = FollowUpStatus.DUE;
            updatedAt = now;
        }
    }

    /** The application got an answer or was withdrawn; nothing left to follow up. */
    public void cancel(Instant now) {
        if (isOpen()) {
            status = FollowUpStatus.CANCELLED;
            updatedAt = now;
        }
    }

    /** Still no answer and no time for it now: remind again at {@code until}. */
    public void snooze(Instant until, Instant now) {
        dueAt = until;
        status = FollowUpStatus.SCHEDULED;
        updatedAt = now;
    }

    /** The answer that made it moot was a mistake, so the reminder is on again. */
    public void reopen(Instant now) {
        if (status == FollowUpStatus.CANCELLED) {
            status = FollowUpStatus.SCHEDULED;
            updatedAt = now;
        }
    }

    public void complete(Instant now) {
        status = FollowUpStatus.DONE;
        updatedAt = now;
    }

    public boolean isOpen() {
        return status == FollowUpStatus.SCHEDULED || status == FollowUpStatus.DUE;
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

    public Instant dueAt() {
        return dueAt;
    }

    public FollowUpStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
