package com.jobradar.agent.application.agent;

import com.jobradar.agent.application.AgentSettings;
import com.jobradar.agent.application.port.LlmClient;
import com.jobradar.agent.application.port.LlmException;
import com.jobradar.agent.application.port.LlmRequest;
import com.jobradar.agent.application.port.LlmRequest.ToolSpec;
import com.jobradar.agent.application.port.LlmResponse;
import com.jobradar.agent.application.port.RunCancelledException;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolExecutor;
import com.jobradar.agent.application.tool.ToolOutcome;
import com.jobradar.agent.application.tool.ToolRegistry;
import com.jobradar.agent.domain.RunStatus;
import com.jobradar.agent.domain.RunTotals;
import com.jobradar.agent.domain.StepKind;
import com.jobradar.agent.domain.chat.ChatMessage;
import com.jobradar.agent.domain.chat.HistoryTrimmer;
import com.jobradar.agent.domain.chat.TokenEstimator;
import com.jobradar.agent.domain.chat.ToolCall;
import com.jobradar.agent.domain.chat.ToolResultEnvelope;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The copilot's agent loop, written out by hand rather than delegated to a framework (ADR 0008), so that
 * every guardrail is a line of code that can be read and tested:
 *
 * <pre>
 * messages = [system prompt, history trimmed to budget, user message]
 * for step in 1..maxSteps:
 *     response = model(messages, tools)            // streamed; tokens go to the client
 *     if no tool calls: that is the answer, stop
 *     run the calls (in parallel), append each result wrapped as data, continue
 * on the last step the model gets no tools and must answer with what it has
 * </pre>
 *
 * Every model call and tool call is written to the run's journal as soon as it finishes. The loop stops
 * early when the run's token budget is spent or the client goes away.
 */
public final class AgentLoop {

    static final String STEP_LIMIT_NOTE = "You have reached the step limit for this answer. Do not call tools. "
            + "Answer now from the tool results above, and say plainly what you could not find out.";
    static final String BUDGET_ANSWER = "I stopped before finishing because this answer reached its usage limit. "
            + "Ask a narrower question, or ask me to continue from here.";
    static final String STEP_LIMIT_ANSWER = "I reached the step limit for one answer before finishing. "
            + "Ask me to continue, or ask a narrower question.";
    static final String EMPTY_ANSWER = "I could not put an answer together this time. Please try asking again.";

    private final LlmClient llm;
    private final ToolRegistry registry;
    private final ToolExecutor executor;
    private final AgentSettings settings;
    private final JsonMapper json;

    public AgentLoop(LlmClient llm, ToolRegistry registry, ToolExecutor executor, AgentSettings settings,
            JsonMapper json) {
        this.llm = llm;
        this.registry = registry;
        this.executor = executor;
        this.settings = settings;
        this.json = json;
    }

    /**
     * Runs one turn. Model failures end the run as FAILED and a cancellation as CANCELLED; the outcome says
     * which, with the totals spent until then.
     */
    public RunOutcome run(RunInput input, RunListener listener, RunJournal journal) {
        RunState state = new RunState();
        try {
            return loop(input, listener, journal, state);
        } catch (RunCancelledException e) {
            // The client left; what was spent so far still belongs on the run.
            return RunOutcome.cancelled(state.totals);
        }
    }

    private RunOutcome loop(RunInput input, RunListener listener, RunJournal journal, RunState state) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(input.systemPrompt()));
        messages.addAll(HistoryTrimmer.trim(input.history(), settings.historyTokenBudget()));
        messages.add(ChatMessage.user(input.userMessage()));
        List<ToolSpec> tools = registry.definitionsFor(input.mode());
        ToolContext context = new ToolContext(input.userId(), input.conversationId(), input.runId(), input.mode(),
                input.cancellation());

        int newSince = messages.size() - 1;
        for (int step = 1; step <= settings.maxSteps(); step++) {
            input.cancellation().throwIfCancelled();
            boolean lastStep = step == settings.maxSteps();
            if (step > 1 && state.totals.tokens() + estimate(messages) > settings.runTokenBudget()) {
                return finalAnswer(RunStatus.BUDGET_EXCEEDED, BUDGET_ANSWER, true, state.totals, listener, journal);
            }
            List<ChatMessage> request = new ArrayList<>(messages);
            if (lastStep) {
                request.add(ChatMessage.system(STEP_LIMIT_NOTE));
            }
            List<ToolSpec> offered = lastStep ? List.of() : tools;
            LlmResponse response;
            long started = System.nanoTime();
            try {
                response = llm.stream(new LlmRequest(settings.profile(), input.userId(), "agent", request, offered,
                        null, settings.temperature(), settings.maxOutputTokens()), listener::token,
                        input.cancellation());
            } catch (LlmException e) {
                journal.step(StepKind.LLM, "llm", llmInput(step, request, newSince, offered), null, elapsedMs(started),
                        e.problemType() + ": " + e.getMessage());
                return RunOutcome.failed(state.totals, e.getMessage(), e.problemType());
            }
            state.totals = state.totals.plusLlm(response.usage().inputTokens(), response.usage().outputTokens(),
                    response.usage().costUsd(), response.provider(), response.model());
            journal.step(StepKind.LLM, "llm", llmInput(step, request, newSince, offered), llmOutput(response),
                    elapsedMs(started), null);

            ChatMessage reply = response.message() == null ? ChatMessage.assistant("", List.of()) : response.message();
            if (!reply.hasToolCalls() || lastStep) {
                // Reaching the last step means the model was still working when it was told to stop.
                RunStatus status = lastStep && (step > 1 || reply.hasToolCalls()) ? RunStatus.MAX_STEPS
                        : RunStatus.COMPLETED;
                if (reply.content().isBlank()) {
                    String fallback = status == RunStatus.MAX_STEPS ? STEP_LIMIT_ANSWER : EMPTY_ANSWER;
                    return finalAnswer(status, fallback, true, state.totals, listener, journal);
                }
                return finalAnswer(status, reply.content(), false, state.totals, listener, journal);
            }

            List<ToolCall> calls = reply.toolCalls();
            messages.add(ChatMessage.assistant(reply.content(), calls));
            journal.assistant(reply.content(), calls);
            calls.forEach(listener::toolCall);
            List<ToolOutcome> outcomes = executor.executeAll(calls, context, listener::toolResult);
            newSince = messages.size();
            for (ToolOutcome outcome : outcomes) {
                String modelContent = ToolResultEnvelope.wrap(outcome.call().name(), resultText(outcome));
                messages.add(ChatMessage.tool(outcome.call().id(), modelContent));
                journal.tool(outcome, modelContent);
                journal.step(StepKind.TOOL, outcome.call().name(), toolInput(outcome), toolOutput(outcome),
                        outcome.latencyMs(), outcome.error());
            }
            state.totals = state.totals.plusTools(outcomes.size());
        }
        // Unreachable: the last step always answers.
        throw new IllegalStateException("the agent loop ended without an answer");
    }

    /** What one run has spent so far, kept outside the loop so a cancelled run still reports it. */
    private static final class RunState {
        private RunTotals totals = RunTotals.ZERO;
    }

    /** Stores the final answer; {@code stream} sends it to the client when the model did not already. */
    private RunOutcome finalAnswer(RunStatus status, String answer, boolean stream, RunTotals totals,
            RunListener listener, RunJournal journal) {
        if (stream) {
            listener.token(answer);
        }
        return RunOutcome.answered(status, answer, journal.assistant(answer, List.of()), totals);
    }

    /** The result as the model reads it: compact JSON, cut to the per-result budget. */
    private String resultText(ToolOutcome outcome) {
        ObjectNode body = json.createObjectNode();
        body.put("ok", outcome.result().ok());
        body.put("summary", outcome.result().summary());
        body.set("data", outcome.result().data());
        String text = body.toString();
        int max = TokenEstimator.chars(settings.toolResultTokenBudget());
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max) + "\n[truncated: " + (text.length() - max)
                + " more characters were left out; ask for something narrower if you need them]";
    }

    private static int estimate(List<ChatMessage> messages) {
        return messages.stream().mapToInt(ChatMessage::approxTokens).sum();
    }

    private JsonNode llmInput(int step, List<ChatMessage> request, int newSince, List<ToolSpec> offered) {
        ObjectNode input = json.createObjectNode();
        input.put("step", step);
        input.put("profile", settings.profile());
        input.put("messageCount", request.size());
        input.put("approxInputTokens", estimate(request));
        ArrayNode toolNames = input.putArray("tools");
        offered.forEach(t -> toolNames.add(t.name()));
        // Earlier messages are in the message table; the step keeps what was new for this call.
        ArrayNode fresh = input.putArray("newMessages");
        for (ChatMessage m : request.subList(Math.min(newSince, request.size()), request.size())) {
            ObjectNode node = fresh.addObject();
            node.put("role", m.role().wire());
            node.put("content", m.content());
            if (m.toolCallId() != null) {
                node.put("toolCallId", m.toolCallId());
            }
        }
        return StepPayloads.bounded(input, settings.stepPayloadMaxChars());
    }

    private JsonNode llmOutput(LlmResponse response) {
        ObjectNode output = json.createObjectNode();
        output.put("provider", response.provider());
        output.put("model", response.model());
        output.put("finishReason", response.finishReason());
        if (response.message() != null) {
            output.put("content", response.message().content());
            ArrayNode calls = output.putArray("toolCalls");
            for (ToolCall call : response.message().toolCalls()) {
                ObjectNode c = calls.addObject();
                c.put("id", call.id());
                c.put("name", call.name());
                c.set("arguments", call.arguments());
            }
        }
        ObjectNode usage = output.putObject("usage");
        usage.put("inputTokens", response.usage().inputTokens());
        usage.put("outputTokens", response.usage().outputTokens());
        usage.put("costUsd", response.usage().costUsd());
        return StepPayloads.bounded(output, settings.stepPayloadMaxChars());
    }

    private JsonNode toolInput(ToolOutcome outcome) {
        ObjectNode input = json.createObjectNode();
        input.put("callId", outcome.call().id());
        input.set("arguments", outcome.call().arguments());
        return StepPayloads.bounded(input, settings.stepPayloadMaxChars());
    }

    private JsonNode toolOutput(ToolOutcome outcome) {
        ObjectNode output = json.createObjectNode();
        output.put("ok", outcome.result().ok());
        output.put("summary", outcome.result().summary());
        output.set("data", outcome.result().data());
        return StepPayloads.bounded(output, settings.stepPayloadMaxChars());
    }

    private static long elapsedMs(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }
}
