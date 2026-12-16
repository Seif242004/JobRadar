package com.jobradar.llmgateway.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DomainTest {

    @Test
    void fitTruncatesPadsAndNormalises() {
        float[] truncated = VectorFitter.fit(new float[] {3, 4, 12}, 2);
        float[] padded = VectorFitter.fit(new float[] {3, 4}, 4);

        assertThat(truncated).containsExactly(new float[] {0.6f, 0.8f}, offset(1e-6f));
        assertThat(padded).containsExactly(new float[] {0.6f, 0.8f, 0, 0}, offset(1e-6f));
    }

    @Test
    void zeroVectorsStayZero() {
        assertThat(VectorFitter.fit(new float[] {0, 0}, 3)).containsExactly(0f, 0f, 0f);
    }

    @Test
    void budgetPolicyRefusesPaidModelsOnceAnyCapIsReached() {
        ModelSpec paid = new ModelSpec("p", "m", null, EnumSet.of(Capability.CHAT), BigDecimal.ONE, BigDecimal.ONE,
                null, null, false, Map.of());
        ModelSpec free = new ModelSpec("f", "m", null, EnumSet.of(Capability.CHAT), BigDecimal.ZERO, BigDecimal.ZERO,
                null, null, false, Map.of());
        BudgetLimits limits = new BudgetLimits(new BigDecimal("10"), new BigDecimal("1"), 3);

        assertThat(BudgetPolicy.allows(paid, new BigDecimal("0.1"), limits, new Spend(BigDecimal.ZERO, BigDecimal.ZERO, 0)))
                .isTrue();
        assertThat(BudgetPolicy.allows(paid, new BigDecimal("0.1"), limits, new Spend(BigDecimal.ZERO, BigDecimal.ZERO, 3)))
                .isFalse();
        assertThat(BudgetPolicy.allows(paid, new BigDecimal("0.6"), limits,
                new Spend(BigDecimal.ZERO, new BigDecimal("0.5"), 0))).isFalse();
        assertThat(BudgetPolicy.allows(paid, BigDecimal.ZERO, limits, new Spend(BigDecimal.TEN, BigDecimal.ZERO, 0)))
                .isFalse();
        assertThat(BudgetPolicy.allows(free, BigDecimal.ZERO, limits, new Spend(BigDecimal.TEN, BigDecimal.TEN, 99)))
                .isTrue();
        assertThat(BudgetPolicy.exhausted(limits, new Spend(BigDecimal.ZERO, BigDecimal.ONE, 0))).isTrue();
        assertThat(BudgetPolicy.exhausted(new BudgetLimits(null, null, null),
                new Spend(BigDecimal.TEN, BigDecimal.TEN, 99))).isFalse();
    }

    @Test
    void costIsPricedPerMillionTokens() {
        ModelSpec spec = new ModelSpec("p", "m", null, EnumSet.of(Capability.CHAT), new BigDecimal("3"),
                new BigDecimal("15"), null, null, false, Map.of());

        assertThat(spec.cost(1_000_000, 0)).isEqualByComparingTo("3");
        assertThat(spec.cost(2000, 1000)).isEqualByComparingTo("0.021");
    }

    @Test
    void modelRefsSplitAtTheFirstSlash() {
        ModelRef ref = ModelRef.parse("openrouter/meta-llama/llama-3.3-70b-instruct:free");

        assertThat(ref.provider()).isEqualTo("openrouter");
        assertThat(ref.model()).isEqualTo("meta-llama/llama-3.3-70b-instruct:free");
    }
}
