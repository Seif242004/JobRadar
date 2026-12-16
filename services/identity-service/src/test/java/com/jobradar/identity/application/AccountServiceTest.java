package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.RefreshToken;
import com.jobradar.identity.support.InMemoryRefreshTokenRepository;
import com.jobradar.identity.support.InMemoryUserRepository;
import com.jobradar.identity.support.MutableClock;
import com.jobradar.identity.support.TestIdentity;
import com.jobradar.starter.web.ApiException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountServiceTest {

    private final MutableClock clock = MutableClock.at("2026-12-16T10:00:00Z");
    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final InMemoryRefreshTokenRepository refreshTokens = new InMemoryRefreshTokenRepository();
    private final List<Object> events = new ArrayList<>();
    private final AccountService accounts = new AccountService(users, refreshTokens, events::add, clock,
            TestIdentity.properties(false));

    private final AppUser user = users.save(AppUser.register(UUID.randomUUID(), "seif@example.com", "h", "Seif",
            Set.of(), clock.instant()));

    @Test
    void renamesTheAccount() {
        assertThat(accounts.rename(user.id(), "  Seif Tamer ").displayName()).isEqualTo("Seif Tamer");
    }

    @Test
    void deletionScrubsRevokesEverySessionAndPublishesUserDeleted() {
        refreshTokens.save(RefreshToken.issue(UUID.randomUUID(), user.id(), UUID.randomUUID(), "h1", clock.instant(),
                clock.instant().plus(Duration.ofDays(30))));
        refreshTokens.save(RefreshToken.issue(UUID.randomUUID(), user.id(), UUID.randomUUID(), "h2", clock.instant(),
                clock.instant().plus(Duration.ofDays(30))));

        accounts.delete(user.id());

        assertThat(user.isActive()).isFalse();
        assertThat(refreshTokens.all()).allSatisfy(t -> assertThat(t.isRevoked()).isTrue());
        assertThat(events).containsExactly(new UserDeleted(user.id()));
        assertThatThrownBy(() -> accounts.get(user.id()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> accounts.delete(user.id())).isInstanceOf(ApiException.class);
    }

    @Test
    void replaysOnlyDeletionsInsideTheWindow() {
        AppUser old = users.save(AppUser.register(UUID.randomUUID(), "old@example.com", "h", "Old", Set.of(),
                clock.instant()));
        accounts.delete(old.id());
        clock.advance(Duration.ofDays(5));
        accounts.delete(user.id());
        clock.advance(Duration.ofDays(3)); // old was deleted 8 days ago, user 3 days ago
        events.clear();

        assertThat(accounts.replayRecentDeletions()).isOne();
        assertThat(events).containsExactly(new UserDeleted(user.id()));
    }
}
