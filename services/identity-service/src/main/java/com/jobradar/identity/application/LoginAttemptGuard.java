package com.jobradar.identity.application;

import com.jobradar.identity.config.IdentityProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Brute-force protection for password logins. Failures are counted per email address (stops guessing
 * one account's password) and per client IP (stops spraying one password across many accounts) in a
 * fixed window; reaching the limit locks that key for a while.
 *
 * <p>Counters live in memory: cheap, and good enough for one or two instances behind the gateway,
 * which also rate-limits {@code /api/auth/**}. A multi-region deployment would move them to Redis.
 */
@Component
public class LoginAttemptGuard {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptGuard.class);

    private final ConcurrentMap<String, Counter> counters = new ConcurrentHashMap<>();
    private final IdentityProperties.LoginThrottle settings;
    private final Clock clock;

    public LoginAttemptGuard(IdentityProperties properties, Clock clock) {
        this.settings = properties.loginThrottle();
        this.clock = clock;
    }

    /** @throws LoginThrottledException when the address or the IP is currently locked */
    public void ensureAllowed(String email, String ip) {
        Instant now = clock.instant();
        Duration wait = max(remainingLock(emailKey(email), now), remainingLock(ipKey(ip), now));
        if (!wait.isZero()) {
            throw new LoginThrottledException(wait);
        }
    }

    public void recordFailure(String email, String ip) {
        Instant now = clock.instant();
        fail(emailKey(email), settings.maxFailuresPerEmail(), now);
        if (ip != null) {
            fail(ipKey(ip), settings.maxFailuresPerIp(), now);
        }
    }

    /** A correct password clears the address's counter; the IP's stays, it may be spraying. */
    public void recordSuccess(String email) {
        counters.remove(emailKey(email));
    }

    /** Drops counters whose window and lock are over, so memory stays bounded. */
    public int purgeStale() {
        Instant now = clock.instant();
        int before = counters.size();
        counters.entrySet().removeIf(e -> e.getValue().isStale(now, settings.window()));
        return before - counters.size();
    }

    private void fail(String key, int limit, Instant now) {
        Counter updated = counters.compute(key, (k, current) -> {
            Counter counter = current == null || current.isStale(now, settings.window())
                    ? new Counter(0, now, null)
                    : current;
            int failures = counter.failures() + 1;
            Instant lockedUntil = failures >= limit && counter.lockedUntil() == null
                    ? now.plus(settings.lockout())
                    : counter.lockedUntil();
            return new Counter(failures, counter.windowStart(), lockedUntil);
        });
        if (updated.failures() == limit) {
            // Log the kind of key only: the key itself is an email address or IP.
            log.warn("login locked kind={} failures={} lockout={}", key.substring(0, key.indexOf(':')),
                    updated.failures(), settings.lockout());
        }
    }

    private Duration remainingLock(String key, Instant now) {
        if (key == null) {
            return Duration.ZERO;
        }
        Counter counter = counters.get(key);
        if (counter == null || counter.lockedUntil() == null || !now.isBefore(counter.lockedUntil())) {
            return Duration.ZERO;
        }
        return Duration.between(now, counter.lockedUntil());
    }

    private static Duration max(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    private static String emailKey(String email) {
        return "email:" + email;
    }

    private static String ipKey(String ip) {
        return ip == null ? null : "ip:" + ip;
    }

    /** Failures since {@code windowStart}; {@code lockedUntil} is set once the limit was reached. */
    record Counter(int failures, Instant windowStart, Instant lockedUntil) {

        /** Nothing left to remember: a lock has run out, or (without a lock) the counting window is over. */
        boolean isStale(Instant now, Duration window) {
            if (lockedUntil != null) {
                return !now.isBefore(lockedUntil);
            }
            return !now.isBefore(windowStart.plus(window));
        }
    }
}
