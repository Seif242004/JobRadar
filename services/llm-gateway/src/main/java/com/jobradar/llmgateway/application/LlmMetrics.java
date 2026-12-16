package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.Usage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;

/**
 * Micrometer meters, scraped by Prometheus: {@code llm_calls_total}, {@code llm_call_duration_seconds},
 * {@code llm_tokens_total}, {@code llm_cost_usd_total} and {@code llm_cache_total}. Tags stay low-cardinality
 * (provider, model, outcome; never user ids).
 */
public class LlmMetrics {

    private final MeterRegistry registry;

    public LlmMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void attempt(ModelRef ref, Attempt.Outcome outcome, Duration latency) {
        Counter.builder("llm.calls").description("Provider attempts by outcome")
                .tag("provider", ref.provider()).tag("model", ref.model()).tag("outcome", outcome.wire())
                .register(registry).increment();
        if (outcome != Attempt.Outcome.SKIPPED) {
            Timer.builder("llm.call.duration").description("Provider call latency")
                    .tag("provider", ref.provider()).tag("model", ref.model()).tag("outcome", outcome.wire())
                    .register(registry).record(latency);
        }
    }

    public void usage(ModelRef ref, Usage usage) {
        Counter.builder("llm.tokens").tag("provider", ref.provider()).tag("model", ref.model()).tag("direction", "input")
                .register(registry).increment(usage.inputTokens());
        Counter.builder("llm.tokens").tag("provider", ref.provider()).tag("model", ref.model()).tag("direction", "output")
                .register(registry).increment(usage.outputTokens());
        Counter.builder("llm.cost.usd").description("Estimated spend from catalog prices")
                .tag("provider", ref.provider()).tag("model", ref.model())
                .register(registry).increment(usage.costUsd().doubleValue());
    }

    public void cache(String kind, boolean hit) {
        Counter.builder("llm.cache").tag("kind", kind).tag("result", hit ? "hit" : "miss").register(registry).increment();
    }
}
