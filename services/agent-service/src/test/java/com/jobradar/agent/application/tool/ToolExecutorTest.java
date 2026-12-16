package com.jobradar.agent.application.tool;

import static com.jobradar.agent.testing.ScriptedLlmClient.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.DownstreamException;
import com.jobradar.agent.application.port.RunCancelledException;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.ToolRisk;
import com.jobradar.agent.domain.chat.ToolCall;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class ToolExecutorTest {

    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicInteger executions = new AtomicInteger();

    @AfterEach
    void stop() {
        threads.shutdownNow();
    }

    private Tool tool(String name, Set<ConversationMode> modes, BiFunction<JsonNode, ToolContext, ToolResult> body) {
        return new Tool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return name;
            }

            @Override
            public JsonNode parameters() {
                return Schemas.parse("""
                        {"type": "object", "additionalProperties": false,
                         "properties": {"postingId": {"type": "string", "format": "uuid"}}}""");
            }

            @Override
            public ToolRisk risk() {
                return ToolRisk.READ;
            }

            @Override
            public Set<ConversationMode> modes() {
                return modes;
            }

            @Override
            public ToolResult execute(JsonNode arguments, ToolContext context) {
                executions.incrementAndGet();
                return body.apply(arguments, context);
            }
        };
    }

    private ToolExecutor executor(Duration timeout, Tool... tools) {
        return new ToolExecutor(new ToolRegistry(List.of(tools)), new JsonSchemaValidator(), threads, timeout);
    }

    private static ToolContext context(Cancellation cancellation) {
        return new ToolContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), ConversationMode.GENERAL,
                cancellation);
    }

    @Test
    void independentCallsRunInParallelAndComeBackInCallOrder() {
        CountDownLatch bothStarted = new CountDownLatch(2);
        BiFunction<JsonNode, ToolContext, ToolResult> waitForSibling = (args, ctx) -> {
            bothStarted.countDown();
            try {
                // Only passes when the sibling runs at the same time.
                return bothStarted.await(2, TimeUnit.SECONDS) ? ToolResult.ok("together", null)
                        : ToolResult.error("alone", "ran alone");
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        };
        ToolExecutor executor = executor(Duration.ofSeconds(5),
                tool("slow_a", Set.of(ConversationMode.GENERAL), waitForSibling),
                tool("slow_b", Set.of(ConversationMode.GENERAL), (a, c) -> {
                    ToolResult r = waitForSibling.apply(a, c);
                    return ToolResult.ok("b " + r.summary(), null);
                }));
        List<ToolOutcome> seen = new CopyOnWriteArrayList<>();

        List<ToolOutcome> outcomes = executor.executeAll(List.of(call("1", "slow_a", "{}"), call("2", "slow_b", "{}")),
                context(Cancellation.none()), seen::add);

        assertThat(outcomes).extracting(o -> o.result().summary()).containsExactly("together", "b together");
        assertThat(seen).hasSize(2);
    }

    @Test
    void anUnknownToolIsRejectedWithAMessageForTheModel() {
        ToolExecutor executor = executor(Duration.ofSeconds(1));

        ToolOutcome outcome = executor.executeAll(List.of(call("1", "send_email", "{}")), context(Cancellation.none()),
                o -> { }).getFirst();

        assertThat(outcome.result().ok()).isFalse();
        assertThat(outcome.result().data().path("error").asString()).isEqualTo("unknown_tool");
        assertThat(outcome.result().summary()).contains("no tool named 'send_email'");
    }

    @Test
    void invalidArgumentsNeverReachTheToolAndTheErrorsGoBack() {
        ToolExecutor executor = executor(Duration.ofSeconds(1),
                tool("explain_match", Set.of(ConversationMode.GENERAL), (a, c) -> ToolResult.ok("ran", null)));

        List<ToolOutcome> outcomes = executor.executeAll(List.of(
                call("1", "explain_match", "{\"postingId\": \"seventy-two\"}"),
                new ToolCall("2", "explain_match", ScriptedLlmClientJson.text("not an object"))),
                context(Cancellation.none()), o -> { });

        assertThat(executions).hasValue(0);
        assertThat(outcomes.get(0).result().data().path("error").asString()).isEqualTo("invalid_arguments");
        assertThat(outcomes.get(0).result().summary()).contains("$.postingId: must be a UUID").contains("call the tool again");
        assertThat(outcomes.get(1).result().summary()).contains("must be a JSON object");
    }

    @Test
    void aToolNotOfferedInThisModeIsRejected() {
        ToolExecutor executor = executor(Duration.ofSeconds(1),
                tool("propose_application", Set.of(ConversationMode.GENERAL), (a, c) -> ToolResult.ok("ran", null)));
        ToolContext cvBuilder = new ToolContext(UUID.randomUUID(), null, null, ConversationMode.CV_BUILDER, null);

        ToolOutcome outcome = executor.executeAll(List.of(call("1", "propose_application", "{}")), cvBuilder, o -> { })
                .getFirst();

        assertThat(executions).hasValue(0);
        assertThat(outcome.result().data().path("error").asString()).isEqualTo("tool_not_available");
    }

    @Test
    void downstreamFailuresBecomeResultsAndDoNotFailSiblings() {
        ToolExecutor executor = executor(Duration.ofSeconds(2),
                tool("missing", Set.of(ConversationMode.GENERAL), (a, c) -> {
                    throw new DownstreamException("matching-service", 404, "posting 1 does not exist");
                }),
                tool("broken", Set.of(ConversationMode.GENERAL), (a, c) -> {
                    throw new DownstreamException("tailoring-service", 503, "unavailable");
                }),
                tool("buggy", Set.of(ConversationMode.GENERAL), (a, c) -> {
                    throw new IllegalStateException("bug");
                }),
                tool("fine", Set.of(ConversationMode.GENERAL), (a, c) -> ToolResult.ok("fine", null)));

        List<ToolOutcome> outcomes = executor.executeAll(List.of(call("1", "missing", "{}"), call("2", "broken", "{}"),
                call("3", "buggy", "{}"), call("4", "fine", "{}")), context(Cancellation.none()), o -> { });

        assertThat(outcomes).extracting(o -> o.result().data().path("error").asString(""))
                .containsExactly("not_found", "service_error", "tool_failed", "");
        assertThat(outcomes.get(1).result().summary()).contains("tailoring-service").contains("HTTP 503");
        assertThat(outcomes.get(2).error()).contains("IllegalStateException");
        assertThat(outcomes.get(3).result().ok()).isTrue();
    }

    @Test
    void aToolThatTakesTooLongIsStopped() {
        ToolExecutor executor = executor(Duration.ofMillis(200),
                tool("stuck", Set.of(ConversationMode.GENERAL), (a, c) -> {
                    try {
                        Thread.sleep(5_000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return ToolResult.ok("late", null);
                }));

        ToolOutcome outcome = executor.executeAll(List.of(call("1", "stuck", "{}")), context(Cancellation.none()),
                o -> { }).getFirst();

        assertThat(outcome.result().data().path("error").asString()).isEqualTo("timeout");
        assertThat(outcome.error()).isEqualTo("timeout");
    }

    @Test
    void cancellingTheRunStopsWaitingForTools() {
        Cancellation cancellation = new Cancellation();
        ToolExecutor executor = executor(Duration.ofSeconds(10),
                tool("stuck", Set.of(ConversationMode.GENERAL), (a, c) -> {
                    cancellation.cancel();
                    try {
                        Thread.sleep(5_000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return ToolResult.ok("late", null);
                }));

        assertThatThrownBy(() -> executor.executeAll(List.of(call("1", "stuck", "{}")), context(cancellation), o -> { }))
                .isInstanceOf(RunCancelledException.class);
    }

    @Test
    void nothingRunsWhenTheRunIsAlreadyCancelled() {
        Cancellation cancellation = new Cancellation();
        cancellation.cancel();
        ToolExecutor executor = executor(Duration.ofSeconds(1),
                tool("fine", Set.of(ConversationMode.GENERAL), (a, c) -> ToolResult.ok("fine", null)));

        assertThatThrownBy(() -> executor.executeAll(List.of(call("1", "fine", "{}")), context(cancellation), o -> { }))
                .isInstanceOf(RunCancelledException.class);
        assertThat(executions).hasValue(0);
    }

    /** A JSON string node, which is what a model's malformed arguments arrive as. */
    private static final class ScriptedLlmClientJson {
        static JsonNode text(String value) {
            return tools.jackson.databind.node.JsonNodeFactory.instance.stringNode(value);
        }
    }
}
