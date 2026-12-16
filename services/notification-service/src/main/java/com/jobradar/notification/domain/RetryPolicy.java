package com.jobradar.notification.domain;

import java.time.Duration;
import java.util.Optional;

/**
 * Exponential back-off for channel sends: 30 s, 2 min, 8 min, 32 min, then give up (by default). A
 * flaky push service gets time to recover, while a broken subscription stops costing requests.
 */
public record RetryPolicy(int maxAttempts, Duration firstDelay, double factor, Duration maxDelay) {

    public RetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        if (factor < 1) {
            throw new IllegalArgumentException("factor must be at least 1");
        }
    }

    public static RetryPolicy defaults() {
        return new RetryPolicy(5, Duration.ofSeconds(30), 4, Duration.ofHours(1));
    }

    /** The wait before the next attempt, or empty when {@code attemptsMade} used up the budget. */
    public Optional<Duration> delayAfter(int attemptsMade) {
        if (attemptsMade >= maxAttempts) {
            return Optional.empty();
        }
        double millis = firstDelay.toMillis() * Math.pow(factor, Math.max(0, attemptsMade - 1));
        return Optional.of(Duration.ofMillis((long) Math.min(millis, maxDelay.toMillis())));
    }
}
