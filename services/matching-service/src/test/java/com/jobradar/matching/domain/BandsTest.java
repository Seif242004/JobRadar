package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.jobradar.contracts.events.Band;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Band and priority rules, ported from v1's BandsTests, plus the clock-free rank key. */
class BandsTest {

    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");

    @Test
    void hotIsUnderTwoHoursWithFitOfAtLeast80() {
        assertThat(Bands.classify(Duration.ofMinutes(119), 80.0, null)).isEqualTo(Band.HOT);
        assertThat(Bands.classify(Duration.ofMinutes(119), 79.9, null)).isEqualTo(Band.WARM);
        assertThat(Bands.classify(Duration.ofHours(2), 95.0, null)).isEqualTo(Band.WARM);
    }

    @Test
    void withoutAFitScoreAgeAloneDecidesTheHotBand() {
        assertThat(Bands.classify(Duration.ofMinutes(10), null, null)).isEqualTo(Band.HOT);
    }

    @Test
    void warmIsUnderSevenDaysAndBacklogIsOlder() {
        assertThat(Bands.classify(Duration.ofHours(23), 90.0, null)).isEqualTo(Band.WARM);
        assertThat(Bands.classify(Duration.ofDays(7).minusSeconds(1), 90.0, null)).isEqualTo(Band.WARM);
        assertThat(Bands.classify(Duration.ofDays(7), 90.0, null)).isEqualTo(Band.BACKLOG);
    }

    @Test
    void aClosingDatePutsThePostingInTheDeadlineBandWhateverItsAge() {
        Instant deadline = NOW.plus(Duration.ofDays(10));
        assertThat(Bands.classify(Duration.ofMinutes(5), 90.0, deadline)).isEqualTo(Band.DEADLINE);
        assertThat(Bands.classify(Duration.ofDays(5), 90.0, deadline)).isEqualTo(Band.DEADLINE);
    }

    @Test
    void priorityHalvesEverySixHours() {
        assertThat(Bands.priority(80, Duration.ZERO)).isCloseTo(80.0, within(1e-9));
        assertThat(Bands.priority(80, Duration.ofHours(6))).isCloseTo(40.0, within(1e-9));
        assertThat(Bands.priority(80, Duration.ofHours(12))).isCloseTo(20.0, within(1e-9));
    }

    @Test
    void aStrongMatchFromThisMorningOutranksASlightlyBetterOneFromYesterday() {
        assertThat(Bands.priority(85, Duration.ofHours(4))).isGreaterThan(Bands.priority(90, Duration.ofHours(26)));
    }

    @Test
    void ageCountsFromTheEarlierOfPostedAtAndFirstSeenAt() {
        Instant firstSeen = NOW.minus(Duration.ofHours(1));
        assertThat(Bands.age(NOW.minus(Duration.ofHours(5)), firstSeen, NOW)).isEqualTo(Duration.ofHours(5));
        assertThat(Bands.age(null, firstSeen, NOW)).isEqualTo(Duration.ofHours(1));
        // A postedAt after firstSeenAt (clock skew at the source) never makes a posting younger.
        assertThat(Bands.age(NOW, firstSeen, NOW)).isEqualTo(Duration.ofHours(1));
        assertThat(Bands.age(null, NOW.plusSeconds(60), NOW)).isEqualTo(Duration.ZERO);
    }

    @Test
    void rankKeyOrdersMatchesExactlyAsPriorityDoesAtAnyMoment() {
        Instant morning = NOW.minus(Duration.ofHours(4));
        Instant yesterday = NOW.minus(Duration.ofHours(26));
        double keyMorning85 = Bands.rankKey(85.0, morning);
        double keyYesterday90 = Bands.rankKey(90.0, yesterday);

        for (Instant at : new Instant[] {NOW, NOW.plus(Duration.ofDays(3))}) {
            double pMorning = Bands.priority(85, Duration.between(morning, at));
            double pYesterday = Bands.priority(90, Duration.between(yesterday, at));
            assertThat(Double.compare(keyMorning85, keyYesterday90)).isEqualTo(Double.compare(pMorning, pYesterday));
        }
    }

    @Test
    void rankKeyGrowsByOneEverySixHoursOfFreshnessAndByOneForEachDoublingOfFit() {
        assertThat(Bands.rankKey(80.0, NOW.plus(Duration.ofHours(6))) - Bands.rankKey(80.0, NOW)).isCloseTo(1.0, within(1e-6));
        assertThat(Bands.rankKey(80.0, NOW) - Bands.rankKey(40.0, NOW)).isCloseTo(1.0, within(1e-9));
    }

    @Test
    void aMatchWithoutFitRanksBelowAScoredOneOfTheSameAge() {
        assertThat(Bands.rankKey(null, NOW)).isLessThan(Bands.rankKey(1.0, NOW));
    }

    @Test
    void theBandWindowMirrorsTheRules() {
        BandWindow window = BandWindow.at(NOW);
        assertThat(window.hotSince()).isEqualTo(NOW.minus(Duration.ofHours(2)));
        assertThat(window.warmSince()).isEqualTo(NOW.minus(Duration.ofDays(7)));
        assertThat(window.hotMinFit()).isEqualTo(80.0);
    }
}
