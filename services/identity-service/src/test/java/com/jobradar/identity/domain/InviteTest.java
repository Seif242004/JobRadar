package com.jobradar.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InviteTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    private static final UUID ADMIN = UUID.randomUUID();

    @Test
    void anUnboundInviteCanBeRedeemedByAnyoneBeforeItExpires() {
        Invite invite = Invite.issue("ABCD-EFGH-JKMN-PQRS", ADMIN, null, NOW, NOW.plus(Duration.ofDays(7)));
        invite.ensureRedeemableBy("anyone@example.com", NOW.plus(Duration.ofDays(6)));
        assertThat(invite.status(NOW)).isEqualTo(Invite.Status.PENDING);
    }

    @Test
    void aBoundInviteAcceptsOnlyItsAddressIgnoringCase() {
        Invite invite = Invite.issue("C", ADMIN, "Friend@Example.com", NOW, NOW.plus(Duration.ofDays(1)));
        assertThat(invite.email()).isEqualTo("friend@example.com");
        invite.ensureRedeemableBy("FRIEND@example.com", NOW);
        assertThatThrownBy(() -> invite.ensureRedeemableBy("other@example.com", NOW))
                .isInstanceOfSatisfying(InviteNotRedeemableException.class,
                        e -> assertThat(e.reason()).isEqualTo(InviteNotRedeemableException.Reason.EMAIL_MISMATCH));
    }

    @Test
    void anExpiredInviteIsRejected() {
        Invite invite = Invite.issue("C", ADMIN, null, NOW, NOW.plus(Duration.ofDays(1)));
        assertThatThrownBy(() -> invite.ensureRedeemableBy("a@b.c", NOW.plus(Duration.ofDays(1))))
                .isInstanceOfSatisfying(InviteNotRedeemableException.class,
                        e -> assertThat(e.reason()).isEqualTo(InviteNotRedeemableException.Reason.EXPIRED));
        assertThat(invite.status(NOW.plus(Duration.ofDays(2)))).isEqualTo(Invite.Status.EXPIRED);
    }

    @Test
    void anInviteIsSingleUse() {
        Invite invite = Invite.issue("C", ADMIN, null, NOW, NOW.plus(Duration.ofDays(1)));
        UUID user = UUID.randomUUID();
        invite.redeem(user, NOW);
        assertThat(invite.usedBy()).isEqualTo(user);
        assertThat(invite.status(NOW)).isEqualTo(Invite.Status.USED);
        assertThatThrownBy(() -> invite.redeem(UUID.randomUUID(), NOW))
                .isInstanceOfSatisfying(InviteNotRedeemableException.class,
                        e -> assertThat(e.reason()).isEqualTo(InviteNotRedeemableException.Reason.ALREADY_USED));
    }

    @Test
    void mustExpireAfterCreation() {
        assertThatThrownBy(() -> Invite.issue("C", ADMIN, null, NOW, NOW)).isInstanceOf(IllegalArgumentException.class);
    }
}
