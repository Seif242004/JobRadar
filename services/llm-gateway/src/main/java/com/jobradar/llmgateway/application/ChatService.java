package com.jobradar.llmgateway.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.llmgateway.application.port.ResponseCache;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ModelSpec;
import com.jobradar.llmgateway.domain.Role;
import com.jobradar.llmgateway.domain.TokenEstimator;
import com.jobradar.llmgateway.domain.ToolCall;
import com.jobradar.llmgateway.domain.Usage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/** Chat completions: validation, response cache, routing, and streaming with ledger accounting. */
public class ChatService {

    private final Router router;
    private final ResponseCache cache;
    private final LlmMetrics metrics;
    private final ChatSettings settings;

    public ChatService(Router router, ResponseCache cache, LlmMetrics metrics, ChatSettings settings) {
        this.router = router;
        this.cache = cache;
        this.metrics = metrics;
        this.settings = settings;
    }

    public ChatResult chat(ChatCommand received) {
        validate(received.request());
        ChatCommand command = received.withoutContactDetails();
        RouteSpec spec = spec(command, false);
        boolean cacheable = settings.cacheEnabled() && CacheKeys.cacheable(command.request(), false);
        String key = cacheable ? CacheKeys.chatKey(command.profile(), command.request()) : null;
        if (cacheable) {
            Optional<ResponseCache.CachedChat> hit = cache.getChat(key);
            metrics.cache("chat", hit.isPresent());
            if (hit.isPresent()) {
                ResponseCache.CachedChat cached = hit.get();
                router.recordCacheHit(spec, new ModelRef(cached.provider(), cached.model()), cached.usage());
                return new ChatResult(UuidV7.next().toString(), cached.provider(), cached.model(), cached.message(),
                        cached.finishReason(), cached.usage().withCost(BigDecimal.ZERO), List.of(), true);
            }
        }
        Router.Routed<ChatResponse> routed = router.route(spec, candidate -> {
            ChatResponse response = candidate.provider().chat().chat(command.request().withModel(candidate.model().id()));
            return Router.Served.fresh(response, response.usage());
        }, candidate -> Optional.empty());
        ChatResponse response = routed.value();
        String provider = routed.candidate().provider().id();
        String model = routed.candidate().model().id();
        if (cacheable) {
            cache.putChat(key, new ResponseCache.CachedChat(provider, model, response.message(),
                    response.finishReason(), routed.usage()), settings.chatTtl());
        }
        return new ChatResult(UuidV7.next().toString(), provider, model, response.message(), response.finishReason(),
                routed.usage(), routed.attempts(), false);
    }

    /**
     * Streams a chat answer to the listener. Falls back to the next candidate only while nothing has been
     * sent yet; once tokens are out, a failure ends the stream with an error event.
     */
    public void stream(ChatCommand received, ChatStreamListener listener) {
        Router.Routed<Stream<ChatChunk>> routed;
        ChatCommand command = received.withoutContactDetails();
        try {
            validate(command.request());
            routed = router.routeDeferred(spec(command, true), candidate -> Router.Served.fresh(
                    candidate.provider().chat().stream(command.request().withModel(candidate.model().id())), Usage.ZERO));
        } catch (RuntimeException e) {
            listener.error(e);
            return;
        }
        StreamAssembler assembler = new StreamAssembler();
        try (Stream<ChatChunk> chunks = routed.value()) {
            chunks.forEach(chunk -> {
                assembler.accept(chunk);
                switch (chunk) {
                    case ChatChunk.Token token -> listener.token(token.text());
                    case ChatChunk.ToolCallReady ready -> listener.toolCall(ready.call());
                    case ChatChunk.Finished finished -> { }
                }
            });
        } catch (ChatStreamListener.ClientGoneException gone) {
            // The answer was cut short by the caller, not the provider; bill what was generated.
            routed.completion().succeeded(assembler.usage(command.request()));
            return;
        } catch (RuntimeException e) {
            routed.completion().failed(e);
            listener.error(e);
            return;
        }
        Usage usage = routed.completion().succeeded(assembler.usage(command.request()));
        listener.done(new ChatResult(UuidV7.next().toString(), routed.candidate().provider().id(),
                routed.candidate().model().id(), assembler.message(), assembler.finishReason(), usage,
                routed.attempts(), false));
    }

    private RouteSpec spec(ChatCommand command, boolean streaming) {
        ChatRequest request = command.request();
        Set<Capability> required = EnumSet.of(Capability.CHAT);
        boolean historyHasTools = request.messages().stream()
                .anyMatch(m -> m.role() == Role.TOOL || m.hasToolCalls());
        if (request.usesTools() || historyHasTools) {
            required.add(Capability.TOOLS);
        }
        if (request.wantsJson()) {
            required.add(Capability.JSON);
        }
        if (streaming) {
            required.add(Capability.STREAMING);
        }
        int inputTokens = TokenEstimator.estimateChars(request.approximateCharacters());
        int outputTokens = request.maxTokens() != null ? request.maxTokens() : settings.defaultMaxTokens();
        Function<ModelSpec, BigDecimal> estimate = model -> model.cost(inputTokens, outputTokens);
        return new RouteSpec(command.profile(), command.userId(), command.purpose(), required, estimate);
    }

    private static void validate(ChatRequest request) {
        if (request.messages().isEmpty()) {
            throw LlmGatewayException.invalidRequest("messages must not be empty");
        }
        for (ChatMessage m : request.messages()) {
            if (m.role() == Role.TOOL && (m.toolCallId() == null || m.toolCallId().isBlank())) {
                throw LlmGatewayException.invalidRequest("a tool message needs toolCallId");
            }
        }
        if (request.toolChoice().mode() == com.jobradar.llmgateway.domain.ToolChoice.Mode.TOOL
                && request.tools().stream().noneMatch(t -> t.name().equals(request.toolChoice().name()))) {
            throw LlmGatewayException.invalidRequest("toolChoice names a tool that is not in tools");
        }
    }

    /** Rebuilds a complete response from streamed chunks, for the done event and the ledger. */
    static final class StreamAssembler {
        private final StringBuilder text = new StringBuilder();
        private final List<ToolCall> toolCalls = new ArrayList<>();
        private FinishReason finishReason;
        private Usage usage;

        void accept(ChatChunk chunk) {
            switch (chunk) {
                case ChatChunk.Token token -> text.append(token.text());
                case ChatChunk.ToolCallReady ready -> toolCalls.add(ready.call());
                case ChatChunk.Finished finished -> {
                    finishReason = finished.reason();
                    usage = finished.usage();
                }
            }
        }

        ChatMessage message() {
            return ChatMessage.assistant(text.toString(), toolCalls);
        }

        FinishReason finishReason() {
            if (finishReason != null) {
                return finishReason;
            }
            return toolCalls.isEmpty() ? FinishReason.STOP : FinishReason.TOOL_CALLS;
        }

        /** Provider-reported usage, or an estimate when the provider sent none (some do not in streams). */
        Usage usage(ChatRequest request) {
            if (usage != null && (usage.inputTokens() > 0 || usage.outputTokens() > 0)) {
                return usage;
            }
            return Usage.tokens(TokenEstimator.estimateChars(request.approximateCharacters()),
                    TokenEstimator.estimate(text.toString()));
        }
    }
}
