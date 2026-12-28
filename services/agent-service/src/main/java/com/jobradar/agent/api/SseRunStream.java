package com.jobradar.agent.api;

import com.jobradar.agent.application.agent.RunListener;
import com.jobradar.agent.application.agent.RunOutcome;
import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.RunCancelledException;
import com.jobradar.agent.application.tool.ToolOutcome;
import com.jobradar.agent.domain.RunStatus;
import com.jobradar.agent.domain.chat.ToolCall;
import com.jobradar.starter.web.ApiException;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Writes a run to the client as typed Server-Sent Events: {@code token} {text}, {@code tool_call}
 * {id, name, arguments}, {@code tool_result} {id, name, ok, summary, result}, then {@code done}
 * {messageId, runId, status, usage} or {@code error} (a problem detail). Tool results arrive from worker
 * threads, so writes are serialised. A failed write means the client left: the run is cancelled.
 */
final class SseRunStream implements RunListener {

    private final SseEmitter emitter;
    private final Cancellation cancellation;
    private boolean closed;

    SseRunStream(SseEmitter emitter, Cancellation cancellation) {
        this.emitter = emitter;
        this.cancellation = cancellation;
    }

    @Override
    public void token(String text) {
        send("token", Map.of("text", text));
    }

    @Override
    public void toolCall(ToolCall call) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", call.id());
        data.put("name", call.name());
        data.put("arguments", call.arguments());
        send("tool_call", data);
    }

    @Override
    public void toolResult(ToolOutcome outcome) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", outcome.call().id());
        data.put("name", outcome.call().name());
        data.put("ok", outcome.result().ok());
        data.put("summary", outcome.result().summary());
        data.put("result", outcome.result().data());
        send("tool_result", data);
    }

    /** Sends the closing event for the outcome and completes the response. */
    void finish(UUID runId, RunOutcome outcome) {
        try {
            if (outcome.status() == RunStatus.FAILED) {
                send("error", problem(runId, outcome));
            } else if (outcome.status() != RunStatus.CANCELLED) {
                Map<String, Object> usage = new LinkedHashMap<>();
                usage.put("inputTokens", outcome.totals().inputTokens());
                usage.put("outputTokens", outcome.totals().outputTokens());
                usage.put("costUsd", outcome.totals().costUsd());
                usage.put("steps", outcome.totals().steps());
                Map<String, Object> done = new LinkedHashMap<>();
                done.put("messageId", outcome.messageId());
                done.put("runId", runId);
                done.put("status", outcome.status().name());
                done.put("usage", usage);
                send("done", done);
            }
        } catch (RunCancelledException e) {
            // The client is gone; nothing left to tell it.
        }
        complete();
    }

    synchronized void complete() {
        if (!closed) {
            closed = true;
            emitter.complete();
        }
    }

    private synchronized void send(String event, Object data) {
        if (closed) {
            throw new RunCancelledException();
        }
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            closed = true;
            cancellation.cancel();
            throw new RunCancelledException();
        }
    }

    static Map<String, Object> problem(UUID runId, RunOutcome outcome) {
        String slug = outcome.problemType() == null ? "agent-error" : outcome.problemType();
        int status = switch (slug) {
            case "budget-exhausted" -> 429;
            case "no-model-set-up", "no-provider-available", "gateway-unreachable" -> 503;
            default -> 502;
        };
        String title = switch (slug) {
            case "budget-exhausted" -> "AI budget used up for today";
            case "no-model-set-up" -> "No AI model is set up";
            case "no-provider-available", "gateway-unreachable" -> "No AI model is available right now";
            default -> "The copilot could not answer";
        };
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", ApiException.TYPE_BASE + slug);
        problem.put("title", title);
        problem.put("status", status);
        problem.put("detail", outcome.error() == null ? title : outcome.error());
        problem.put("runId", runId);
        return problem;
    }
}
