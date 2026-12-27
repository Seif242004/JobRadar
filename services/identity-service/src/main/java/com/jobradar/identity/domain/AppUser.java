package com.jobradar.identity.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * An account. Deletion is soft: the row stays (so the nightly job can re-announce {@code user.deleted}
 * for a week), but every personal field is overwritten, so identity keeps no PII after the user
 * leaves and the email address becomes free to register again.
 */
@Entity
@Table(name = "app_user")
public class AppUser {

    /** Never a valid BCrypt hash, so no password can ever match a deleted account. */
    static final String UNUSABLE_PASSWORD = "!deleted";

    @Id
    private UUID id;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "app_user_role", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private Set<Role> roles = EnumSet.noneOf(Role.class);

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Optimistic lock; also tells Spring Data that a fresh object (null version) needs an insert. */
    @Version
    private Long version;

    protected AppUser() {
        // for JPA
    }

    private AppUser(UUID id, String email, String passwordHash, String displayName, Set<Role> roles, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.email = EmailAddress.normalize(email);
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
        this.displayName = requireDisplayName(displayName);
        this.roles = EnumSet.copyOf(roles);
        this.roles.add(Role.USER);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /** A new account; it always holds {@link Role#USER}, plus whatever extra roles are given. */
    public static AppUser register(UUID id, String email, String passwordHash, String displayName, Set<Role> roles,
            Instant now) {
        return new AppUser(id, email, passwordHash, displayName, roles.isEmpty() ? Set.of(Role.USER) : roles, now);
    }

    public void rename(String newDisplayName) {
        ensureActive();
        this.displayName = requireDisplayName(newDisplayName);
    }

    /** Makes the account an administrator. Granting it twice is a no-op. */
    public void grantAdmin() {
        ensureActive();
        roles.add(Role.ADMIN);
    }

    /** Replaces the password hash; the caller has already checked the old password and the new one's policy. */
    public void changePassword(String newPasswordHash) {
        ensureActive();
        this.passwordHash = Objects.requireNonNull(newPasswordHash, "newPasswordHash");
    }

    /** The same password under a hash of the current cost; does nothing if the password has changed since. */
    public void rehashPassword(String checkedHash, String newPasswordHash) {
        ensureActive();
        if (passwordHash.equals(checkedHash)) {
            this.passwordHash = Objects.requireNonNull(newPasswordHash, "newPasswordHash");
        }
    }

    public void recordLogin(Instant now) {
        ensureActive();
        this.lastLoginAt = now;
    }

    /** Soft-deletes and scrubs personal data. Deleting twice is a no-op. */
    public void delete(Instant now) {
        if (deletedAt != null) {
            return;
        }
        this.deletedAt = now;
        this.email = "deleted+" + id + "@users.invalid";
        this.displayName = "Deleted user";
        this.passwordHash = UNUSABLE_PASSWORD;
    }

    public boolean isActive() {
        return deletedAt == null;
    }

    public boolean isAdmin() {
        return roles.contains(Role.ADMIN);
    }

    private void ensureActive() {
        if (!isActive()) {
            throw new IllegalStateException("account " + id + " is deleted");
        }
    }

    private static String requireDisplayName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("display name is required");
        }
        String trimmed = name.strip();
        if (trimmed.length() > 100) {
            throw new IllegalArgumentException("display name must be at most 100 characters");
        }
        return trimmed;
    }

    public UUID id() {
        return id;
    }

    public String email() {
        return email;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public String displayName() {
        return displayName;
    }

    /** Roles in a stable order (USER before ADMIN) so tokens are deterministic. */
    public Set<Role> roles() {
        return EnumSet.copyOf(roles);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant lastLoginAt() {
        return lastLoginAt;
    }

    public Instant deletedAt() {
        return deletedAt;
    }
}
