package com.jobradar.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BaseCvTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void keepsTheGivenOrderWithoutDuplicates() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        BaseCv cv = BaseCv.create(UUID.randomUUID(), UUID.randomUUID(), "Backend", List.of(c, a, c, b), NOW);
        assertThat(cv.bulletIds()).containsExactly(c, a, b);
    }

    @Test
    void removingABulletClosesTheGap() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        BaseCv cv = BaseCv.create(UUID.randomUUID(), UUID.randomUUID(), "Backend", List.of(a, b, c), NOW);
        assertThat(cv.removeBullet(b, NOW)).isTrue();
        assertThat(cv.removeBullet(b, NOW)).isFalse();
        assertThat(cv.bulletIds()).containsExactly(a, c);
    }
}
