package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.Role;
import com.jobradar.identity.support.InMemoryUserRepository;
import com.jobradar.identity.support.MutableClock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AdminBootstrapTest {

    private final MutableClock clock = MutableClock.at("2026-12-16T10:00:00Z");
    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final List<Object> events = new ArrayList<>();

    private AdminBootstrap bootstrap(String email, String password) {
        var properties = new IdentityProperties(false, null, null, null, Duration.ofDays(7), 4, null, null,
                new IdentityProperties.BootstrapAdmin(email, password, null), null, null, null);
        return new AdminBootstrap(users, encoder, events::add, properties, clock);
    }

    @Test
    void createsTheFirstAdministratorOnAnEmptyDatabase() {
        bootstrap("Admin@Example.com", "a long admin password").run(new DefaultApplicationArguments());

        AppUser admin = users.findByEmail("admin@example.com").orElseThrow();
        assertThat(admin.roles()).containsExactly(Role.USER, Role.ADMIN);
        assertThat(admin.displayName()).isEqualTo("Administrator");
        assertThat(encoder.matches("a long admin password", admin.passwordHash())).isTrue();
        assertThat(events).containsExactly(new UserRegistered(admin.id(), "admin@example.com", "Administrator"));
    }

    @Test
    void doesNothingOnceAnyUserExists() {
        users.save(AppUser.register(UUID.randomUUID(), "someone@example.com", "h", "S", Set.of(), clock.instant()));
        bootstrap("admin@example.com", "a long admin password").run(new DefaultApplicationArguments());
        assertThat(users.count()).isOne();
    }

    @Test
    void doesNothingWhenNotConfigured() {
        bootstrap(null, null).run(new DefaultApplicationArguments());
        assertThat(users.count()).isZero();
    }

    @Test
    void refusesAWeakAdminPassword() {
        assertThatThrownBy(() -> bootstrap("admin@example.com", "admin").run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JOBRADAR_ADMIN_PASSWORD");
    }
}
