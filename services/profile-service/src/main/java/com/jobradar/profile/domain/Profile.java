package com.jobradar.profile.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * The root row of a user's profile. Every other table hangs off it with {@code on delete cascade},
 * so erasing a user is a single delete. {@code updatedAt} moves whenever anything visible changes.
 * Deliberately unversioned: touching it is last-writer-wins, so two parallel edits of different parts
 * of the profile never conflict on this row.
 */
@Entity
@Table(name = "profile")
public class Profile {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Profile() {}

    public void touch(Instant now) {
        this.updatedAt = now;
    }

    public UUID userId() {
        return userId;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
