package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RetryPolicyTest {

    @Test
    void backsOffExponentiallyThenGivesUp() {
        RetryPolicy policy = RetryPolicy.defaults();

        assertThat(policy.delayAfter(1)).contains(Duration.ofSeconds(30));
        assertThat(policy.delayAfter(2)).contains(Duration.ofMinutes(2));
        assertThat(policy.delayAfter(3)).contains(Duration.ofMinutes(8));
        assertThat(policy.delayAfter(4)).contains(Duration.ofMinutes(32));
        assertThat(policy.delayAfter(5)).isEmpty();
    }

    @Test
    void theDelayIsCapped() {
        RetryPolicy policy = new RetryPolicy(10, Duration.ofMinutes(10), 10, Duration.ofHours(1));
        assertThat(policy.delayAfter(3)).contains(Duration.ofHours(1));
    }

    @Test
    void rejectsNonsense() {
        assertThatThrownBy(() -> new RetryPolicy(0, Duration.ofSeconds(1), 2, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetryPolicy(3, Duration.ofSeconds(1), 0.5, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
