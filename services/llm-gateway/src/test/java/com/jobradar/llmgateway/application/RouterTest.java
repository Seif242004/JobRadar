package com.jobradar.llmgateway.application;

import static com.jobradar.llmgateway.application.Fakes.model;
import static com.jobradar.llmgateway.application.Fakes.registered;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.llmgateway.application.Fakes.BudgetLimitsSpec;
import com.jobradar.llmgateway.application.Fakes.Harness;
import com.jobradar.llmgateway.application.Fakes.ScriptedProvider;
import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.application.port.UsageRecord;
import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ToolDefinition;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class RouterTest {

    private final ScriptedProvider paid = new ScriptedProvider("paid");
    private final ScriptedProvider backup = new ScriptedProvider("backup");
    private final ScriptedProvider free = new ScriptedProvider("free");
    private final UUID user = UUID.randomUUID();

    private Harness harness(BudgetLimitsSpec limits, boolean paidEnabled) {
        return new Harness(List.of(
                registered(paid, paidEnabled, model("paid", "big", 3.0, 15.0)),
                registered(backup, true, model("backup", "mid", 0.5, 1.0)),
                registered(free, true, model("free", "small", 0, 0),
                        model("free", "tooly", 0, 0, Capability.CHAT, Capability.TOOLS))),
                Map.of("smart", List.of("paid/big", "backup/mid", "free/small"),
                        "tools", List.of("free/small", "free/tooly")),
                limits);
    }

    private static ChatCommand ask(String profile, UUID user) {
        return new ChatCommand(profile, user, "test", ChatRequest.of(List.of(ChatMessage.user("hello world"))));
    }

    @Test
    void fallsBackOnRetryableFailuresAndReportsEveryAttempt() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        paid.fails(ProviderException.fromStatus("paid", 429, "slow down"));
        backup.fails(ProviderException.fromStatus("backup", 503, null));
        free.answers("hi from free");

        ChatResult result = h.chat.chat(ask("smart", user));

        assertThat(result.provider()).isEqualTo("free");
        assertThat(result.message().content()).isEqualTo("hi from free");
        assertThat(result.attempts()).extracting(Attempt::provider, Attempt::outcome, Attempt::reason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("paid", Attempt.Outcome.RATE_LIMITED, "http_429"),
                org.assertj.core.groups.Tuple.tuple("backup", Attempt.Outcome.ERROR, "http_503"),
                org.assertj.core.groups.Tuple.tuple("free", Attempt.Outcome.OK, null));
        assertThat(h.ledger.records).extracting(UsageRecord::outcome).containsExactly("rate_limited", "error", "ok");
        assertThat(h.ledger.records).allSatisfy(r -> {
            assertThat(r.userId()).isEqualTo(user);
            assertThat(r.purpose()).isEqualTo("test");
            assertThat(r.profile()).isEqualTo("smart");
        });
    }

    @Test
    void pricesUsageFromTheCatalog() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        paid.answers("ok");

        ChatResult result = h.chat.chat(ask("smart", user));

        // 1000 input tokens at $3/M + 500 output tokens at $15/M
        assertThat(result.usage().costUsd()).isEqualByComparingTo("0.010500");
        assertThat(h.ledger.records.getFirst().costUsd()).isEqualByComparingTo("0.010500");
    }

    @Test
    void skipsDisabledProvidersAndMissingCapabilities() {
        Harness h = harness(BudgetLimitsSpec.NONE, false);
        ChatRequest withTools = new ChatRequest(null, List.of(ChatMessage.user("x")),
                List.of(new ToolDefinition("t", "", null)), null, null, null, null);

        ChatResult smart = h.chat.chat(ask("smart", user));
        ChatResult tools = h.chat.chat(new ChatCommand("tools", user, "test", withTools));

        assertThat(smart.attempts().getFirst()).satisfies(a -> {
            assertThat(a.outcome()).isEqualTo(Attempt.Outcome.SKIPPED);
            assertThat(a.reason()).isEqualTo("disabled");
        });
        assertThat(smart.provider()).isEqualTo("backup");
        assertThat(tools.attempts().getFirst().reason()).isEqualTo("missing_tools");
        assertThat(tools.model()).isEqualTo("tooly");
        assertThat(paid.chatRequests).isEmpty();
    }

    @Test
    void failsFastOnBadRequestWithoutTryingOthers() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        paid.fails(ProviderException.fromStatus("paid", 400, "invalid schema"));

        assertThatThrownBy(() -> h.chat.chat(ask("smart", user))).isInstanceOfSatisfying(LlmGatewayException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.getMessage()).contains("invalid schema");
            assertThat(e.attempts()).singleElement().extracting(Attempt::outcome).isEqualTo(Attempt.Outcome.REJECTED);
        });
        assertThat(backup.chatRequests).isEmpty();
        assertThat(h.router.breaker("paid").getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void aRouteWithNoKeyAtAllSaysSoInsteadOfSoundingBusy() {
        Harness h = new Harness(List.of(registered(paid, false, model("paid", "big", 3.0, 15.0))),
                Map.of("smart", List.of("paid/big")), BudgetLimitsSpec.NONE);

        assertThatThrownBy(() -> h.chat.chat(ask("smart", user))).isInstanceOfSatisfying(LlmGatewayException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(e.type().toString()).endsWith("/no-model-set-up");
        });
    }

    @Test
    void returns503WhenEveryCandidateFails() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        paid.fails(ProviderException.fromStatus("paid", 500, null));
        backup.fails(new ProviderException("backup", ProviderException.Kind.TIMEOUT, 0, "timed out"));
        free.fails(new IllegalStateException("adapter bug"));

        assertThatThrownBy(() -> h.chat.chat(ask("smart", user))).isInstanceOfSatisfying(LlmGatewayException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(e.attempts()).extracting(Attempt::outcome)
                    .containsExactly(Attempt.Outcome.ERROR, Attempt.Outcome.TIMEOUT, Attempt.Outcome.ERROR);
        });
    }

    @Test
    void openCircuitSkipsTheProvider() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        h.router.breaker("paid").transitionToOpenState();
        backup.answers("from backup");

        ChatResult result = h.chat.chat(ask("smart", user));

        assertThat(result.attempts().getFirst().reason()).isEqualTo("circuit_open");
        assertThat(result.provider()).isEqualTo("backup");
        assertThat(paid.chatRequests).isEmpty();
    }

    @Test
    void repeatedFailuresOpenTheCircuit() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        paid.fails(ProviderException.fromStatus("paid", 502, null)).fails(ProviderException.fromStatus("paid", 502, null));

        h.chat.chat(ask("smart", user));
        h.chat.chat(ask("smart", user));
        ChatResult third = h.chat.chat(ask("smart", user));

        assertThat(third.attempts().getFirst().reason()).isEqualTo("circuit_open");
        assertThat(paid.chatRequests).hasSize(2);
    }

    /** Seen live: NVIDIA answered 410 for a retired model on every call. */
    @Test
    void aRetiredModelIsLeftOutWithoutStoppingItsProvider() {
        Harness h = new Harness(List.of(registered(paid, true, model("paid", "old", 0, 0), model("paid", "new", 0, 0))),
                Map.of("smart", List.of("paid/old", "paid/new")), BudgetLimitsSpec.NONE);
        paid.fails(ProviderException.fromStatus("paid", 410, null)).answers("one").answers("two").answers("three");

        ChatResult first = h.chat.chat(ask("smart", user));
        h.chat.chat(ask("smart", user));
        ChatResult third = h.chat.chat(ask("smart", user));

        assertThat(first.message().content()).isEqualTo("one");
        assertThat(first.attempts().getFirst().reason()).isEqualTo("http_410");
        assertThat(third.message().content()).isEqualTo("three");
        assertThat(third.attempts().getFirst().reason()).isEqualTo("model_gone");
        assertThat(paid.chatRequests).extracting(ChatRequest::model).containsExactly("old", "new", "new", "new");
        assertThat(h.router.breaker("paid").getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void whenTheBudgetIsSpentOnlyFreeCandidatesRemain() {
        Harness h = harness(new BudgetLimitsSpec(null, 0.01, null), true);
        h.ledger.record(new UsageRecord(UUID.randomUUID(), user, "x", "paid", "big", "smart", 0, 0,
                new BigDecimal("0.02"), 10, "ok", false, Fakes.CLOCK.instant()));
        free.answers("free answer");

        ChatResult result = h.chat.chat(ask("smart", user));

        assertThat(result.provider()).isEqualTo("free");
        assertThat(result.attempts()).extracting(Attempt::reason).containsExactly("budget", "budget", null);
        assertThat(paid.chatRequests).isEmpty();
    }

    @Test
    void returns429WhenTheBudgetIsSpentAndNoFreeModelIsAvailable() {
        Harness h = new Harness(List.of(registered(paid, true, model("paid", "big", 3.0, 15.0))),
                Map.of("smart", List.of("paid/big")), new BudgetLimitsSpec(1.0, null, null));
        h.ledger.record(new UsageRecord(UUID.randomUUID(), null, "x", "paid", "big", "smart", 0, 0,
                new BigDecimal("1.00"), 10, "ok", false, Fakes.CLOCK.instant()));

        assertThatThrownBy(() -> h.chat.chat(ask("smart", user))).isInstanceOfSatisfying(LlmGatewayException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(e.type().toString()).endsWith("/budget-exhausted");
        });
    }

    @Test
    void perUserCallCapAppliesToPaidModels() {
        Harness h = harness(new BudgetLimitsSpec(null, null, 1), true);
        paid.answers("first");
        free.answers("second");

        assertThat(h.chat.chat(ask("smart", user)).provider()).isEqualTo("paid");
        assertThat(h.chat.chat(ask("smart", user)).provider()).isEqualTo("free");
        // Another user is unaffected.
        paid.answers("other");
        assertThat(h.chat.chat(ask("smart", UUID.randomUUID())).provider()).isEqualTo("paid");
    }

    @Test
    void pinnedModelsBypassProfiles() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        backup.answers("pinned");

        ChatResult result = h.chat.chat(ask("backup/mid", user));

        assertThat(result.provider()).isEqualTo("backup");
        assertThat(result.attempts()).hasSize(1);
        assertThat(backup.chatRequests.getFirst().model()).isEqualTo("mid");
    }

    @Test
    void unknownProfilesAndModelsAreBadRequests() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);

        assertThatThrownBy(() -> h.chat.chat(ask("turbo", user)))
                .isInstanceOfSatisfying(LlmGatewayException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> h.chat.chat(ask("paid/nope", user)))
                .isInstanceOfSatisfying(LlmGatewayException.class, e -> assertThat(e.getMessage()).contains("unknown model"));
    }

    @Test
    void recordsMetricsPerProviderModelAndOutcome() {
        Harness h = harness(BudgetLimitsSpec.NONE, true);
        paid.fails(ProviderException.fromStatus("paid", 429, null));
        backup.answers("ok");

        h.chat.chat(ask("smart", user));

        assertThat(h.meters.get("llm.calls").tags("provider", "paid", "outcome", "rate_limited").counter().count()).isEqualTo(1);
        assertThat(h.meters.get("llm.calls").tags("provider", "backup", "outcome", "ok").counter().count()).isEqualTo(1);
        assertThat(h.meters.get("llm.tokens").tags("provider", "backup", "direction", "input").counter().count())
                .isEqualTo(1000);
    }
}
