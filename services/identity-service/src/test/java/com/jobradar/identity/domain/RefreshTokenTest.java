package com.jobradar.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RefreshTokenTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    private static RefreshToken token() {
        return RefreshToken.issue(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "hash", NOW,
                NOW.plus(Duration.ofDays(30)));
    }

    @Test
    void aFreshTokenIsActiveUntilItExpires() {
        RefreshToken token = token();
        assertThat(token.isActive(NOW)).isTrue();
        assertThat(token.isActive(NOW.plus(Duration.ofDays(30)))).isFalse();
    }

    @Test
    void rotationRecordsTheSuccessorAndDeactivates() {
        RefreshToken token = token();
        UUID successor = UUID.randomUUID();
        token.rotateTo(successor, NOW);
        assertThat(token.wasRotated()).isTrue();
        assertThat(token.replacedBy()).isEqualTo(successor);
        assertThat(token.isActive(NOW)).isFalse();
        assertThatThrownBy(() -> token.rotateTo(UUID.randomUUID(), NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void hashesAreStableHexSha256() {
        assertThat(TokenHash.sha256("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
