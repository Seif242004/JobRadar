package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.identity.domain.Invite;
import com.jobradar.identity.support.InMemoryInviteRepository;
import com.jobradar.identity.support.MutableClock;
import com.jobradar.identity.support.TestIdentity;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InviteServiceTest {

    private final MutableClock clock = MutableClock.at("2026-12-16T10:00:00Z");
    private final InMemoryInviteRepository repository = new InMemoryInviteRepository();
    private final InviteService invites = new InviteService(repository, clock, TestIdentity.properties(false));
    private final UUID admin = UUID.randomUUID();

    @Test
    void createsAnInviteWithTheDefaultValidity() {
        Invite invite = invites.create(admin, null, null);
        assertThat(invite.expiresAt()).isEqualTo(clock.instant().plus(Duration.ofDays(7)));
        assertThat(invite.createdBy()).isEqualTo(admin);
        assertThat(invite.code()).matches("[A-Z2-9]{4}(-[A-Z2-9]{4}){3}");
    }

    @Test
    void canBindToAnAddressAndOverrideTheValidity() {
        Invite invite = invites.create(admin, "Friend@Example.com", Duration.ofDays(1));
        assertThat(invite.email()).isEqualTo("friend@example.com");
        assertThat(invite.expiresAt()).isEqualTo(clock.instant().plus(Duration.ofDays(1)));
    }

    @Test
    void rejectsAValidityAboveNinetyDays() {
        assertThatThrownBy(() -> invites.create(admin, null, Duration.ofDays(91))).isInstanceOf(ApiException.class);
    }

    @Test
    void pagesNewestFirstWithAnOpaqueCursor() {
        List<String> created = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            created.add(invites.create(admin, null, null).code());
            clock.advance(Duration.ofSeconds(1));
        }

        CursorPage<Invite> first = invites.list(null, 2);
        assertThat(first.items()).extracting(Invite::code).containsExactly(created.get(4), created.get(3));
        assertThat(first.nextCursor()).isNotNull();

        CursorPage<Invite> second = invites.list(first.nextCursor(), 2);
        assertThat(second.items()).extracting(Invite::code).containsExactly(created.get(2), created.get(1));

        CursorPage<Invite> last = invites.list(second.nextCursor(), 2);
        assertThat(last.items()).extracting(Invite::code).containsExactly(created.get(0));
        assertThat(last.nextCursor()).isNull();
    }

    @Test
    void rejectsAForgedCursor() {
        assertThatThrownBy(() -> invites.list(CursorPage.encode("garbage"), 2)).isInstanceOf(ApiException.class);
    }

    @Test
    void revokesAnUnusedInviteInAnyCase() {
        Invite invite = invites.create(admin, null, null);
        invites.revoke(invite.code().toLowerCase(java.util.Locale.ROOT));
        assertThat(repository.existsByCode(invite.code())).isFalse();
    }

    @Test
    void aUsedInviteCannotBeRevoked() {
        Invite invite = invites.create(admin, null, null);
        invite.redeem(UUID.randomUUID(), clock.instant());
        assertThatThrownBy(() -> invites.revoke(invite.code()))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.type().toString()).endsWith("/invite-used"));
        assertThat(repository.existsByCode(invite.code())).isTrue();
    }

    @Test
    void anUnknownCodeIs404() {
        assertThatThrownBy(() -> invites.revoke("ZZZZ-ZZZZ-ZZZZ-ZZZZ"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.type().toString()).endsWith("/invite-not-found"));
    }
}
