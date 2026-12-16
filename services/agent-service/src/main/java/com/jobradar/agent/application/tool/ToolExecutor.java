package com.jobradar.agent.application.tool;

import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.DownstreamException;
import com.jobradar.agent.application.port.RunCancelledException;
import com.jobradar.agent.domain.chat.ToolCall;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the tool calls of one model step. Calls in one step are independent by construction (the model
 * issued them together, without seeing each other's results), so they run in parallel, one virtual
 * thread each. Before anything runs, each call is checked: the tool exists, it is offered in this
 * conversation's mode, and its arguments satisfy its schema. A rejected call never executes; its error
 * goes back to the model as the result.
 */
public final class ToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    private final ToolRegistry registry;
    private final JsonSchemaValidator validator;
    private final ExecutorService executor;
    private final Duration timeout;

    /**
     * @param executor runs the calls; in the application it propagates the caller's security context, so
     *                 user-facing calls carry the user's token
     */
    public ToolExecutor(ToolRegistry registry, JsonSchemaValidator validator, ExecutorService executor,
            Duration timeout) {
        this.registry = registry;
        this.validator = validator;
        this.executor = executor;
        this.timeout = timeout;
    }

    /** Receives each outcome as soon as its call finishes (from the worker thread). */
    @FunctionalInterface
    public interface Listener {
        void finished(ToolOutcome outcome);
    }

    /** Executes {@code calls}; outcomes come back in the order of the calls, whatever order they finished in. */
    public List<ToolOutcome> executeAll(List<ToolCall> calls, ToolContext context, Listener listener) {
        Cancellation cancellation = context.cancellation();
        cancellation.throwIfCancelled();
        List<Future<ToolOutcome>> futures = new ArrayList<>();
        for (ToolCall call : calls) {
            futures.add(executor.submit(() -> {
                ToolOutcome outcome = executeOne(call, context);
                listener.finished(outcome);
                return outcome;
            }));
        }
        try (Cancellation.Registration ignored = cancellation.onCancel(() -> futures.forEach(f -> f.cancel(true)))) {
            List<ToolOutcome> outcomes = new ArrayList<>();
            long deadline = System.nanoTime() + timeout.toNanos();
            for (int i = 0; i < futures.size(); i++) {
                outcomes.add(await(futures.get(i), calls.get(i), deadline, listener, cancellation));
            }
            return outcomes;
        }
    }

    private ToolOutcome await(Future<ToolOutcome> future, ToolCall call, long deadline, Listener listener,
            Cancellation cancellation) {
        try {
            return future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            ToolOutcome outcome = new ToolOutcome(call, ToolResult.error("timeout",
                    call.name() + " took longer than " + timeout.toSeconds() + " s and was stopped"),
                    timeout.toMillis(), "timeout");
            listener.finished(outcome);
            return outcome;
        } catch (CancellationException e) {
            throw new RunCancelledException();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RunCancelledException();
        } catch (ExecutionException e) {
            // executeOne catches everything; reaching here means the listener itself failed (client gone).
            if (cancellation.cancelled()) {
                throw new RunCancelledException();
            }
            throw new IllegalStateException("tool listener failed", e.getCause());
        }
    }

    /** Checks and runs one call; never throws, so one bad call cannot fail its siblings. */
    ToolOutcome executeOne(ToolCall call, ToolContext context) {
        long started = System.nanoTime();
        Tool tool = registry.find(call.name()).orElse(null);
        if (tool == null) {
            return rejected(call, started, ToolResult.error("unknown_tool", "There is no tool named '" + call.name()
                    + "'. Use only the tools you were given."));
        }
        if (!tool.modes().contains(context.mode())) {
            return rejected(call, started, ToolResult.error("tool_not_available",
                    call.name() + " is not available in this conversation."));
        }
        if (call.arguments() == null || !call.arguments().isObject()) {
            return rejected(call, started, ToolResult.error("invalid_arguments",
                    "Arguments must be a JSON object matching the tool's schema."));
        }
        List<String> errors = validator.validate(tool.parameters(), call.arguments());
        if (!errors.isEmpty()) {
            return rejected(call, started, ToolResult.error("invalid_arguments",
                    "The arguments do not match the schema of " + call.name() + ": " + String.join("; ", errors)
                            + ". Fix them and call the tool again."));
        }
        try {
            ToolResult result = tool.execute(call.arguments(), context);
            return new ToolOutcome(call, result, elapsedMs(started), result.ok() ? null : result.summary());
        } catch (DownstreamException e) {
            String message = e.notFound()
                    ? "Not found: " + e.getMessage()
                    : e.service() + " could not complete the request" + (e.status() > 0 ? " (HTTP " + e.status() + ")" : "")
                            + ": " + e.getMessage();
            return new ToolOutcome(call, ToolResult.error(e.notFound() ? "not_found" : "service_error", message),
                    elapsedMs(started), message);
        } catch (RunCancelledException e) {
            return new ToolOutcome(call, ToolResult.error("cancelled", "The run was cancelled."), elapsedMs(started),
                    "cancelled");
        } catch (RuntimeException e) {
            log.warn("Tool {} failed", call.name(), e);
            return new ToolOutcome(call, ToolResult.error("tool_failed", call.name() + " failed unexpectedly."),
                    elapsedMs(started), e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static ToolOutcome rejected(ToolCall call, long started, ToolResult result) {
        return new ToolOutcome(call, result, elapsedMs(started), result.summary());
    }

    private static long elapsedMs(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }
}
