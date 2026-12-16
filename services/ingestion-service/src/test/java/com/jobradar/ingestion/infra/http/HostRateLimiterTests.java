package com.jobradar.ingestion.infra.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HostRateLimiterTests {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-10T12:00:00Z"));
    private final List<Duration> waits = new ArrayList<>();
    private final HostRateLimiter limiter = new HostRateLimiter(clock, waits::add);

    @Test
    void requestsToOneHostAreSpacedEvenly() {
        assertThat(limiter.reserve("api.lever.co", 6)).isZero();
        assertThat(limiter.reserve("api.lever.co", 6)).isEqualTo(Duration.ofSeconds(10));
        assertThat(limiter.reserve("API.LEVER.CO", 6)).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    void hostsHaveSeparateBudgets() {
        limiter.reserve("api.lever.co", 1);

        assertThat(limiter.reserve("api.ashbyhq.com", 1)).isZero();
    }

    @Test
    void aSlotInThePastIsNotOwed() {
        limiter.reserve("remotive.com", 2);
        clock.advance(Duration.ofMinutes(5));

        assertThat(limiter.reserve("remotive.com", 2)).isZero();
    }

    @Test
    void acquireSleepsForTheWaitAndZeroMeansUnlimited() {
        limiter.acquire("himalayas.app", 30);
        limiter.acquire("himalayas.app", 30);
        limiter.acquire("himalayas.app", 0);
        limiter.acquire("himalayas.app", 0);

        assertThat(waits).containsExactly(Duration.ofSeconds(2));
    }
}
