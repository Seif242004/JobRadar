package com.jobradar.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AppUserTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void everyAccountHoldsTheUserRoleAndANormalizedEmail() {
        AppUser admin = AppUser.register(UUID.randomUUID(), " Admin@Example.COM ", "hash", "Admin", Set.of(Role.ADMIN), NOW);
        assertThat(admin.email()).isEqualTo("admin@example.com");
        assertThat(admin.roles()).containsExactly(Role.USER, Role.ADMIN);
        assertThat(admin.isAdmin()).isTrue();
    }

    @Test
    void deletionScrubsPersonalDataAndIsIdempotent() {
        UUID id = UUID.randomUUID();
        AppUser user = AppUser.register(id, "seif@example.com", "$2a$hash", "Seif", Set.of(Role.USER), NOW);
        user.delete(NOW);
        assertThat(user.isActive()).isFalse();
        assertThat(user.email()).isEqualTo("deleted+" + id + "@users.invalid").doesNotContain("seif");
        assertThat(user.displayName()).isEqualTo("Deleted user");
        assertThat(user.passwordHash()).isEqualTo(AppUser.UNUSABLE_PASSWORD);

        user.delete(NOW.plusSeconds(60));
        assertThat(user.deletedAt()).isEqualTo(NOW);
    }

    @Test
    void aDeletedAccountCannotBeRenamed() {
        AppUser user = AppUser.register(UUID.randomUUID(), "a@b.c", "h", "A", Set.of(), NOW);
        user.delete(NOW);
        assertThatThrownBy(() -> user.rename("B")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void displayNamesAreTrimmedAndBounded() {
        AppUser user = AppUser.register(UUID.randomUUID(), "a@b.c", "h", "  Seif  ", Set.of(), NOW);
        assertThat(user.displayName()).isEqualTo("Seif");
        assertThatThrownBy(() -> user.rename(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> user.rename("x".repeat(101))).isInstanceOf(IllegalArgumentException.class);
    }
}
