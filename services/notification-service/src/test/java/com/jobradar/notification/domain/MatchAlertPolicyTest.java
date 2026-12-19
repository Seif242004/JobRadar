package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.Band;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MatchAlertPolicyTest {

    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    static final UUID USER = UUID.randomUUID();
    static final UUID POSTING = UUID.randomUUID();

    final MatchAlertPolicy policy = new MatchAlertPolicy(Duration.ofMinutes(60), Duration.ofMinutes(15));

    @Test
    void aStrongFreshMatchWithItsCvIsAnApplyNow() {
        assertThat(policy.decide(candidate(Band.HOT, 85.0, 59, 2, true, null), 85, NOW))
                .isEqualTo(AlertDecision.APPLY_NOW);
    }

    @Test
    void theCvMayComeBeforeOrAfterTheScore() {
        AlertCandidate cvOnly = new AlertCandidate(USER, POSTING, null, false, null, null, null, UUID.randomUUID(),
                80.0, null);
        assertThat(policy.decide(cvOnly, 85, NOW)).isEqualTo(AlertDecision.NOTHING);
        assertThat(policy.decide(candidate(Band.HOT, 90.0, 10, 0, true, null), 85, NOW))
                .isEqualTo(AlertDecision.APPLY_NOW);
    }

    @Test
    void aStrongFreshMatchWaitsForItsCv() {
        AlertDecision decision = policy.decide(candidate(Band.HOT, 92.0, 5, 3, false, null), 85, NOW);

        assertThat(decision).isEqualTo(new AlertDecision.WaitForCv(NOW.minus(Duration.ofMinutes(3)).plusSeconds(15 * 60)));
    }

    @Test
    void theWaitNeverRunsPastTheApplyNowHour() {
        // Posted 55 minutes ago: the posting stops being "fresh" in 5 minutes, before the 15-minute window.
        AlertDecision decision = policy.decide(candidate(Band.HOT, 92.0, 55, 0, false, null), 85, NOW);

        assertThat(decision).isEqualTo(new AlertDecision.WaitForCv(NOW.plus(Duration.ofMinutes(5))));
    }

    @Test
    void whenTheCvDoesNotComeInTimeItIsANormalHotPush() {
        assertThat(policy.decide(candidate(Band.HOT, 92.0, 20, 15, false, null), 85, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
    }

    @Test
    void aHotMatchBelowTheThresholdIsPushedAtOnce() {
        assertThat(policy.decide(candidate(Band.HOT, 84.9, 5, 0, true, null), 85, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
        assertThat(policy.decide(candidate(Band.HOT, null, 5, 0, false, null), 85, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
    }

    @Test
    void anHourOldPostingIsNoLongerAnApplyNow() {
        assertThat(policy.decide(candidate(Band.HOT, 95.0, 60, 0, true, null), 85, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
    }

    @Test
    void theUsersOwnThresholdApplies() {
        assertThat(policy.decide(candidate(Band.HOT, 80.0, 5, 0, true, null), 75, NOW))
                .isEqualTo(AlertDecision.APPLY_NOW);
        assertThat(policy.decide(candidate(Band.HOT, 90.0, 5, 0, true, null), 95, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
    }

    @Test
    void warmMatchesAreBatchedOnce() {
        assertThat(policy.decide(candidate(Band.WARM, 70.0, 30, 0, false, null), 85, NOW))
                .isEqualTo(AlertDecision.BATCH);
        assertThat(policy.decide(candidate(Band.WARM, 70.0, 30, 0, false, AlertOutcome.WARM_BATCH), 85, NOW))
                .isEqualTo(AlertDecision.NOTHING);
    }

    @Test
    void aStrongMatchFoundLateIsStillPushedWhileItIsNewToTheUser() {
        // Posted a day ago, first scored for this user ten minutes ago, above their own threshold.
        assertThat(policy.decide(candidate(Band.WARM, 88.0, 24 * 60, 10, false, null), 85, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
        assertThat(policy.decide(candidate(Band.WARM, 72.0, 24 * 60, 10, false, null), 70, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
    }

    @Test
    void aReScoreNeverReplaysOlderStrongMatches() {
        // Scored for the user four hours ago and batched then; a CV change re-scores it now.
        assertThat(policy.decide(candidate(Band.WARM, 88.0, 24 * 60, 4 * 60, false, AlertOutcome.WARM_BATCH), 85,
                NOW)).isEqualTo(AlertDecision.NOTHING);
    }

    @Test
    void aStrongMatchOlderThanThreeDaysIsNotPushed() {
        assertThat(policy.decide(candidate(Band.WARM, 95.0, 73 * 60, 0, false, null), 85, NOW))
                .isEqualTo(AlertDecision.BATCH);
    }

    @Test
    void aQueuedWarmMatchThatTurnsHotIsStillPushed() {
        assertThat(policy.decide(candidate(Band.HOT, 70.0, 30, 0, false, AlertOutcome.WARM_BATCH), 85, NOW))
                .isEqualTo(AlertDecision.HOT_PUSH);
    }

    @Test
    void aPostingIsPushedAtMostOnce() {
        assertThat(policy.decide(candidate(Band.HOT, 95.0, 5, 0, true, AlertOutcome.HOT_PUSH), 85, NOW))
                .isEqualTo(AlertDecision.NOTHING);
        assertThat(policy.decide(candidate(Band.HOT, 95.0, 5, 0, true, AlertOutcome.APPLY_NOW), 85, NOW))
                .isEqualTo(AlertDecision.NOTHING);
    }

    @Test
    void ineligibleAndBacklogMatchesStaySilent() {
        AlertCandidate ineligible = new AlertCandidate(USER, POSTING, Band.HOT, false, 95.0,
                NOW.minusSeconds(60), NOW, UUID.randomUUID(), 90.0, null);
        assertThat(policy.decide(ineligible, 85, NOW)).isEqualTo(AlertDecision.NOTHING);
        assertThat(policy.decide(candidate(Band.BACKLOG, 60.0, 600, 0, false, null), 85, NOW))
                .isEqualTo(AlertDecision.NOTHING);
    }

    /**
     * @param ageMinutes        how old the posting is now
     * @param scoredMinutesAgo  when the first match.scored arrived
     */
    static AlertCandidate candidate(Band band, Double fit, long ageMinutes, long scoredMinutesAgo, boolean cv,
            AlertOutcome outcome) {
        return new AlertCandidate(USER, POSTING, band, true, fit, NOW.minus(Duration.ofMinutes(ageMinutes)),
                NOW.minus(Duration.ofMinutes(scoredMinutesAgo)), cv ? UUID.randomUUID() : null, cv ? 81.0 : null,
                outcome);
    }
}
