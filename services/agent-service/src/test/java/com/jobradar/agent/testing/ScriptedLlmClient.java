package com.jobradar.agent.testing;

import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.LlmClient;
import com.jobradar.agent.application.port.LlmException;
import com.jobradar.agent.application.port.LlmRequest;
import com.jobradar.agent.application.port.LlmResponse;
import com.jobradar.agent.domain.chat.ChatMessage;
import com.jobradar.agent.domain.chat.ToolCall;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A deterministic stand-in for llm-gateway: each call takes the next scripted answer (which may look at
 * the request) and streams its text in small chunks, as a real stream would. Every request is kept so
 * tests can assert what the model was shown.
 */
public final class ScriptedLlmClient implements LlmClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Deque<Function<LlmRequest, LlmResponse>> agentScript = new ArrayDeque<>();
    private final Deque<Function<LlmRequest, LlmResponse>> taskScript = new ArrayDeque<>();
    public final List<LlmRequest> requests = new CopyOnWriteArrayList<>();
    public final List<LlmRequest> taskRequests = new CopyOnWriteArrayList<>();
    private int usageIn = 100;
    private int usageOut = 20;

    public ScriptedLlmClient then(LlmResponse response) {
        agentScript.add(r -> response);
        return this;
    }

    public ScriptedLlmClient then(Function<LlmRequest, LlmResponse> answer) {
        agentScript.add(answer);
        return this;
    }

    public ScriptedLlmClient thenFail(LlmException failure) {
        agentScript.add(r -> {
            throw failure;
        });
        return this;
    }

    /** Answers for {@link #complete} (the task prompts behind email drafting and interview prep). */
    public ScriptedLlmClient task(String jsonContent) {
        taskScript.add(r -> text(jsonContent));
        return this;
    }

    public ScriptedLlmClient usagePerCall(int input, int output) {
        this.usageIn = input;
        this.usageOut = output;
        return this;
    }

    @Override
    public synchronized LlmResponse stream(LlmRequest request, TokenSink tokens, Cancellation cancellation) {
        cancellation.throwIfCancelled();
        requests.add(request);
        Function<LlmRequest, LlmResponse> next = agentScript.poll();
        LlmResponse response = next == null ? text("(script exhausted)") : next.apply(request);
        String content = response.message().content();
        for (int i = 0; i < content.length(); i += 12) {
            cancellation.throwIfCancelled();
            tokens.token(content.substring(i, Math.min(content.length(), i + 12)));
        }
        return withUsage(response);
    }

    @Override
    public synchronized LlmResponse complete(LlmRequest request) {
        taskRequests.add(request);
        Function<LlmRequest, LlmResponse> next = taskScript.poll();
        if (next == null) {
            throw new LlmException(503, "no-provider-available", "no scripted task answer left");
        }
        return withUsage(next.apply(request));
    }

    private LlmResponse withUsage(LlmResponse r) {
        return new LlmResponse(r.id(), "scripted", "scripted-model", r.message(), r.finishReason(),
                new LlmResponse.Usage(usageIn, usageOut, new BigDecimal("0.0001")));
    }

    public static LlmResponse text(String content) {
        return new LlmResponse("resp", "scripted", "scripted-model", ChatMessage.assistant(content, List.of()), "stop",
                null);
    }

    public static LlmResponse calls(ToolCall... calls) {
        return new LlmResponse("resp", "scripted", "scripted-model", ChatMessage.assistant("", Arrays.asList(calls)),
                "tool_calls", null);
    }

    public static ToolCall call(String id, String name, String argumentsJson) {
        return new ToolCall(id, name, JSON.readTree(argumentsJson));
    }

    public static JsonNode json(String text) {
        return JSON.readTree(text);
    }
}
