package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class FollowUpRuleTest {

    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void dueAWeekAfterSendingWithNoAnswer() {
        assertThat(FollowUpRule.isDue(ApplicationStatus.SENT, NOW.minus(Duration.ofDays(7)), NOW)).isTrue();
        assertThat(FollowUpRule.isDue(ApplicationStatus.APPLIED_MANUALLY, NOW.minus(Duration.ofDays(9)), NOW)).isTrue();
        assertThat(FollowUpRule.isDue(ApplicationStatus.SENT, NOW.minus(Duration.ofDays(6)), NOW)).isFalse();
    }

    @Test
    void notOnceTheEmployerAnswered() {
        assertThat(FollowUpRule.isDue(ApplicationStatus.INTERVIEW, NOW.minus(Duration.ofDays(30)), NOW)).isFalse();
        assertThat(FollowUpRule.isDue(ApplicationStatus.REJECTED, NOW.minus(Duration.ofDays(30)), NOW)).isFalse();
        assertThat(FollowUpRule.isDue(ApplicationStatus.SENT, null, NOW)).isFalse();
    }
}
