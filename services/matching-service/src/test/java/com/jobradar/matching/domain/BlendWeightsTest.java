package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.jobradar.matching.domain.BlendWeights.Blend;
import com.jobradar.matching.domain.BlendWeights.Signals;
import org.junit.jupiter.api.Test;

class BlendWeightsTest {

    private final BlendWeights weights = new BlendWeights(0.4, 0.2, 0.4);

    @Test
    void allThreeSignalsAreAveragedWithTheConfiguredWeights() {
        Blend blend = weights.blend(new Signals(60.0, 50.0, 90.0));

        // 0.4*60 + 0.2*50 + 0.4*90 = 70
        assertThat(blend.fit()).isCloseTo(70.0, within(1e-9));
        assertThat(blend.effective()).isEqualTo(new BlendWeights(0.4, 0.2, 0.4));
    }

    @Test
    void withoutTheRankerTheOtherWeightsAreRenormalised() {
        Blend blend = weights.blend(new Signals(60.0, null, 90.0));

        // 0.4 and 0.4 become 0.5 and 0.5
        assertThat(blend.fit()).isCloseTo(75.0, within(1e-9));
        assertThat(blend.effective().embedding()).isCloseTo(0.5, within(1e-9));
        assertThat(blend.effective().ranker()).isZero();
        assertThat(blend.effective().llm()).isCloseTo(0.5, within(1e-9));
    }

    @Test
    void withoutTheLlmTheEmbeddingAndRankerCarryTheFit() {
        Blend blend = weights.blend(new Signals(60.0, 30.0, null));

        // weights 0.4/0.6 and 0.2/0.6
        assertThat(blend.fit()).isCloseTo(50.0, within(1e-9));
        assertThat(blend.effective().embedding()).isCloseTo(2.0 / 3, within(1e-9));
    }

    @Test
    void theEmbeddingAloneIsItsOwnFitAsInV1() {
        assertThat(weights.blend(new Signals(64.0, null, null)).fit()).isCloseTo(64.0, within(1e-9));
    }

    @Test
    void weightsNeedNotSumToOne() {
        assertThat(new BlendWeights(2, 1, 2).blend(new Signals(60.0, 50.0, 90.0)).fit()).isCloseTo(70.0, within(1e-9));
    }

    @Test
    void noSignalMeansNoFit() {
        Blend blend = weights.blend(new Signals(null, null, null));

        assertThat(blend.fit()).isNull();
        assertThat(blend.effective()).isEqualTo(BlendWeights.NONE);
    }

    @Test
    void aSignalWithWeightZeroIsIgnored() {
        Blend blend = new BlendWeights(1, 0, 0).blend(new Signals(null, 80.0, null));

        assertThat(blend.fit()).isNull();
    }

    @Test
    void negativeWeightsAreRejected() {
        assertThatThrownBy(() -> new BlendWeights(-0.1, 0.5, 0.5)).isInstanceOf(IllegalArgumentException.class);
    }
}
