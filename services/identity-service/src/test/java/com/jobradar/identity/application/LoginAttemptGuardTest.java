package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.identity.support.MutableClock;
import com.jobradar.identity.support.TestIdentity;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Limits in the test properties: 3 failures per email, 10 per IP, 15 minute window and lockout. */
class LoginAttemptGuardTest {

    private final MutableClock clock = MutableClock.at("2026-12-16T10:00:00Z");
    private final LoginAttemptGuard guard = new LoginAttemptGuard(TestIdentity.properties(false), clock);

    @Test
    void locksAnAddressAfterTheLimitAndSaysHowLongToWait() {
        fail("seif@example.com", "10.0.0.1", 2);
        assertThatCode(() -> guard.ensureAllowed("seif@example.com", "10.0.0.1")).doesNotThrowAnyException();

        fail("seif@example.com", "10.0.0.1", 1);
        assertThatThrownBy(() -> guard.ensureAllowed("seif@example.com", "10.0.0.2"))
                .isInstanceOfSatisfying(LoginThrottledException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(Duration.ofMinutes(15)));
        // Another address from the same IP is still fine: the per-IP limit is higher.
        assertThatCode(() -> guard.ensureAllowed("other@example.com", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void theLockRunsOutAndCountingStartsAfresh() {
        fail("seif@example.com", "10.0.0.1", 3);
        clock.advance(Duration.ofMinutes(15));
        assertThatCode(() -> guard.ensureAllowed("seif@example.com", "10.0.0.1")).doesNotThrowAnyException();

        fail("seif@example.com", "10.0.0.1", 2);
        assertThatCode(() -> guard.ensureAllowed("seif@example.com", "10.0.0.1")).doesNotThrowAnyException();
        fail("seif@example.com", "10.0.0.1", 1);
        assertThatThrownBy(() -> guard.ensureAllowed("seif@example.com", "10.0.0.1"))
                .isInstanceOf(LoginThrottledException.class);
    }

    @Test
    void failuresOutsideTheWindowDoNotAddUp() {
        fail("seif@example.com", "10.0.0.1", 2);
        clock.advance(Duration.ofMinutes(16));
        fail("seif@example.com", "10.0.0.1", 2);
        assertThatCode(() -> guard.ensureAllowed("seif@example.com", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void locksAnIpThatSpraysManyAddresses() {
        for (int i = 0; i < 10; i++) {
            guard.recordFailure("user" + i + "@example.com", "203.0.113.7");
        }
        assertThatThrownBy(() -> guard.ensureAllowed("fresh@example.com", "203.0.113.7"))
                .isInstanceOf(LoginThrottledException.class);
        assertThatCode(() -> guard.ensureAllowed("fresh@example.com", "203.0.113.8")).doesNotThrowAnyException();
    }

    @Test
    void aSuccessfulLoginClearsTheAddressCounter() {
        fail("seif@example.com", "10.0.0.1", 2);
        guard.recordSuccess("seif@example.com");
        fail("seif@example.com", "10.0.0.1", 2);
        assertThatCode(() -> guard.ensureAllowed("seif@example.com", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void staleCountersArePurged() {
        fail("a@example.com", "10.0.0.1", 1);
        fail("b@example.com", "10.0.0.2", 3);
        clock.advance(Duration.ofMinutes(15));
        assertThat(guard.purgeStale()).isEqualTo(4); // two email keys and two IP keys
    }

    private void fail(String email, String ip, int times) {
        for (int i = 0; i < times; i++) {
            guard.recordFailure(email, ip);
        }
    }
}
