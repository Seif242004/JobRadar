package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FitMappingTest {

    private final FitMapping mapping = FitMapping.DEFAULT;

    @Test
    void similarityBetweenPointThreeAndPointSevenMapsLinearlyOntoZeroToHundred() {
        assertThat(mapping.toFit(0.30)).isCloseTo(0.0, within(1e-9));
        assertThat(mapping.toFit(0.50)).isCloseTo(50.0, within(1e-9));
        assertThat(mapping.toFit(0.70)).isCloseTo(100.0, within(1e-9));
    }

    @Test
    void valuesOutsideTheRangeAreClamped() {
        assertThat(mapping.toFit(0.1)).isZero();
        assertThat(mapping.toFit(0.95)).isEqualTo(100.0);
    }

    @Test
    void theFitIsTheMeanOfTheNearestBullets() {
        var nearest = List.of(bullet(0.62), bullet(0.58), bullet(0.54), bullet(0.50), bullet(0.46));

        // mean 0.54 -> (0.54 - 0.30) / 0.40 * 100 = 60
        assertThat(mapping.fitOf(nearest).getAsDouble()).isCloseTo(60.0, within(1e-9));
    }

    @Test
    void noBulletsMeansNoFit() {
        assertThat(mapping.fitOf(List.of())).isEmpty();
    }

    @Test
    void aCeilingAtOrBelowTheFloorIsRejected() {
        assertThatThrownBy(() -> new FitMapping(0.7, 0.3)).isInstanceOf(IllegalArgumentException.class);
    }

    private static NearBullet bullet(double similarity) {
        return new NearBullet(UUID.randomUUID(), "text", similarity);
    }
}
