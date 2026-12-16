package com.jobradar.agent.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AgentRunTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    private static AgentRun run() {
        return AgentRun.start(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "agent-system.v1", NOW);
    }

    @Test
    void finishingRecordsTotalsModelAndOutcome() {
        AgentRun run = run();
        RunTotals totals = RunTotals.ZERO.plusLlm(1000, 200, new BigDecimal("0.002"), "groq", "llama")
                .plusTools(2).plusLlm(1500, 100, new BigDecimal("0.003"), "groq", "llama-2");

        run.finish(totals, RunStatus.COMPLETED, null, NOW.plusSeconds(5));

        assertThat(run.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.steps()).isEqualTo(4);
        assertThat(run.inputTokens()).isEqualTo(2500);
        assertThat(run.outputTokens()).isEqualTo(300);
        assertThat(run.costUsd()).isEqualByComparingTo("0.005");
        assertThat(run.model()).isEqualTo("llama-2");
        assertThat(run.finishedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    void aFinishedRunIsNeverReopenedOrFinishedTwice() {
        AgentRun run = run();
        run.finish(RunTotals.ZERO, RunStatus.CANCELLED, null, NOW);

        assertThatThrownBy(() -> run.finish(RunTotals.ZERO, RunStatus.COMPLETED, null, NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> run().finish(RunTotals.ZERO, RunStatus.RUNNING, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRunningRunStopsBlockingItsConversationWhenStale() {
        AgentRun run = run();

        assertThat(run.activeAt(NOW.plusSeconds(60))).isTrue();
        assertThat(run.activeAt(NOW.plus(AgentRun.STALE_AFTER).plusSeconds(1))).isFalse();
    }

    @Test
    void longErrorsAreTruncated() {
        AgentRun run = run();
        run.finish(RunTotals.ZERO, RunStatus.FAILED, "e".repeat(5000), NOW);

        assertThat(run.error()).hasSize(1000).endsWith("…");
    }
}
