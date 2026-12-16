package com.jobradar.tailoring.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.MatchScored;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TailorPolicyTest {

    private final TailorPolicy policy = new TailorPolicy(60);

    private static MatchScored match(boolean eligible, Band band, Double fit) {
        return new MatchScored(UUID.randomUUID(), UUID.randomUUID(), eligible, fit, null, band, 50, null, 10);
    }

    @Test
    void everyEligibleHotMatchIsTailoredEvenWithoutAFitYet() {
        assertThat(policy.shouldTailor(match(true, Band.HOT, 20.0))).isTrue();
        assertThat(policy.shouldTailor(match(true, Band.HOT, null))).isTrue();
    }

    @Test
    void aWarmMatchNeedsTheConfiguredFit() {
        assertThat(policy.shouldTailor(match(true, Band.WARM, 60.0))).isTrue();
        assertThat(policy.shouldTailor(match(true, Band.WARM, 59.9))).isFalse();
        assertThat(policy.shouldTailor(match(true, Band.WARM, null))).isFalse();
        assertThat(new TailorPolicy(50).shouldTailor(match(true, Band.WARM, 55.0))).isTrue();
    }

    @Test
    void ineligibleAndOtherBandsAreNeverTailored() {
        assertThat(policy.shouldTailor(match(false, Band.HOT, 99.0))).isFalse();
        assertThat(policy.shouldTailor(match(true, Band.BACKLOG, 99.0))).isFalse();
        assertThat(policy.shouldTailor(match(true, Band.DEADLINE, 99.0))).isFalse();
        assertThat(policy.shouldTailor(match(true, Band.INELIGIBLE, 99.0))).isFalse();
        assertThat(policy.shouldTailor(match(true, null, 99.0))).isFalse();
    }
}
