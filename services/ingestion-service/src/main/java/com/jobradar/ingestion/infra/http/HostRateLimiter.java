package com.jobradar.ingestion.infra.http;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Spaces requests to each host evenly: at most {@code perMinute} requests a minute, one slot every
 * {@code 60s / perMinute}. Shared by every source, so two sources on the same host (all Workable
 * boards live on apply.workable.com) share its budget. Callers block on a virtual thread until
 * their slot, which costs nothing.
 */
public class HostRateLimiter {

    /** Waits; replaced in tests so they never sleep. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final ConcurrentMap<String, Instant> nextSlot = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Sleeper sleeper;

    public HostRateLimiter(Clock clock, Sleeper sleeper) {
        this.clock = clock;
        this.sleeper = sleeper;
    }

    public static HostRateLimiter realTime(Clock clock) {
        return new HostRateLimiter(clock, duration -> Thread.sleep(duration));
    }

    /** Blocks until the caller may send one request to {@code host}. A rate of 0 or less means no limit. */
    public void acquire(String host, int perMinute) {
        Duration wait = reserve(host, perMinute);
        if (wait.isZero() || wait.isNegative()) {
            return;
        }
        try {
            sleeper.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for a request slot to " + host, e);
        }
    }

    /** Takes the host's next slot and returns how long until it starts. */
    Duration reserve(String host, int perMinute) {
        if (perMinute <= 0 || host == null) {
            return Duration.ZERO;
        }
        Duration interval = Duration.ofMillis(Math.max(1, 60_000L / perMinute));
        Instant now = clock.instant();
        Instant[] slot = new Instant[1];
        nextSlot.compute(host.toLowerCase(Locale.ROOT), (key, next) -> {
            Instant start = next == null || next.isBefore(now) ? now : next;
            slot[0] = start;
            return start.plus(interval);
        });
        return Duration.between(now, slot[0]);
    }
}
