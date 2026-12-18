package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FitLevelTest {

    @Test
    void theFitScoreAloneDecidesTheLevel() {
        assertThat(FitLevel.of(91.0)).isEqualTo(FitLevel.TOP);
        assertThat(FitLevel.of(75.0)).isEqualTo(FitLevel.TOP);
        assertThat(FitLevel.of(74.9)).isEqualTo(FitLevel.GOOD);
        assertThat(FitLevel.of(55.0)).isEqualTo(FitLevel.GOOD);
        assertThat(FitLevel.of(54.9)).isEqualTo(FitLevel.POSSIBLE);
        assertThat(FitLevel.of(0.0)).isEqualTo(FitLevel.POSSIBLE);
    }

    @Test
    void anUnscoredMatchIsOnlyPossible() {
        assertThat(FitLevel.of(null)).isEqualTo(FitLevel.POSSIBLE);
    }
}
