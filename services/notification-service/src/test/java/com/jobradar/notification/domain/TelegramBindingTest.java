package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TelegramBindingTest {

    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void aCodeBindsOnceWithinItsLifetime() {
        TelegramBinding b = TelegramBinding.start("hash", UUID.randomUUID(), NOW, NOW.plus(Duration.ofMinutes(15)));
        assertThat(b.status(NOW)).isEqualTo(TelegramBinding.Status.PENDING);

        UUID channel = UUID.randomUUID();
        b.bind(channel, NOW.plusSeconds(60));

        assertThat(b.status(NOW.plusSeconds(61))).isEqualTo(TelegramBinding.Status.BOUND);
        assertThat(b.subscriptionId()).isEqualTo(channel);
        assertThatThrownBy(() -> b.bind(UUID.randomUUID(), NOW.plusSeconds(62))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aLateCodeIsRefused() {
        TelegramBinding b = TelegramBinding.start("hash", UUID.randomUUID(), NOW, NOW.plus(Duration.ofMinutes(15)));
        Instant late = NOW.plus(Duration.ofMinutes(15));

        assertThat(b.status(late)).isEqualTo(TelegramBinding.Status.EXPIRED);
        assertThatThrownBy(() -> b.bind(UUID.randomUUID(), late)).isInstanceOf(IllegalStateException.class);
    }
}
