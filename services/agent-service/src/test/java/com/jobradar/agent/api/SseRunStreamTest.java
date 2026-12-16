package com.jobradar.agent.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.application.agent.RunOutcome;
import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.RunCancelledException;
import com.jobradar.agent.domain.RunStatus;
import com.jobradar.agent.domain.RunTotals;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class SseRunStreamTest {

    /** An emitter whose connection can break, recording what was sent. */
    static final class FakeEmitter extends SseEmitter {
        final List<SseEventBuilder> sent = new CopyOnWriteArrayList<>();
        final AtomicBoolean broken = new AtomicBoolean();
        final AtomicBoolean completed = new AtomicBoolean();

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (broken.get()) {
                throw new IOException("Broken pipe");
            }
            sent.add(builder);
        }

        @Override
        public void complete() {
            completed.set(true);
        }
    }

    @Test
    void aBrokenConnectionCancelsTheRunAndStopsFurtherWrites() {
        FakeEmitter emitter = new FakeEmitter();
        Cancellation cancellation = new Cancellation();
        SseRunStream stream = new SseRunStream(emitter, cancellation);
        stream.token("first");
        emitter.broken.set(true);

        assertThatThrownBy(() -> stream.token("second")).isInstanceOf(RunCancelledException.class);
        assertThat(cancellation.cancelled()).isTrue();
        assertThatThrownBy(() -> stream.token("third")).isInstanceOf(RunCancelledException.class);
        assertThat(emitter.sent).hasSize(1);
    }

    @Test
    void aCancelledRunSendsNoClosingEventButCompletes() {
        FakeEmitter emitter = new FakeEmitter();
        SseRunStream stream = new SseRunStream(emitter, new Cancellation());

        stream.finish(UUID.randomUUID(), new RunOutcome(RunStatus.CANCELLED, null, null, RunTotals.ZERO, null, null));

        assertThat(emitter.sent).isEmpty();
        assertThat(emitter.completed).isTrue();
    }

    @Test
    void mapsGatewayFailuresToProblemStatuses() {
        UUID run = UUID.randomUUID();
        Map<String, Object> budget = SseRunStream.problem(run, RunOutcome.failed(RunTotals.ZERO, "spent",
                "budget-exhausted"));
        Map<String, Object> down = SseRunStream.problem(run, RunOutcome.failed(RunTotals.ZERO, null,
                "gateway-unreachable"));
        Map<String, Object> other = SseRunStream.problem(run, RunOutcome.failed(RunTotals.ZERO, "x", null));

        assertThat(budget).containsEntry("status", 429).containsEntry("detail", "spent").containsEntry("runId", run);
        assertThat(down).containsEntry("status", 503).containsEntry("detail", down.get("title"));
        assertThat(other).containsEntry("status", 502)
                .containsEntry("type", "https://jobradar.dev/problems/agent-error");
    }
}
