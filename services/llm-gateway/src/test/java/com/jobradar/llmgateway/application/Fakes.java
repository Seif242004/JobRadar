package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.application.port.BudgetStore;
import com.jobradar.llmgateway.application.port.ChatProvider;
import com.jobradar.llmgateway.application.port.EmbeddingProvider;
import com.jobradar.llmgateway.application.port.ProviderCapabilities;
import com.jobradar.llmgateway.application.port.ResponseCache;
import com.jobradar.llmgateway.application.port.UsageLedger;
import com.jobradar.llmgateway.application.port.UsageRecord;
import com.jobradar.llmgateway.application.port.UsageSummaryRow;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ModelSpec;
import com.jobradar.llmgateway.domain.Spend;
import com.jobradar.llmgateway.domain.Usage;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Stream;

/** In-memory test doubles for the application layer. */
final class Fakes {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC);

    private Fakes() {}

    /** A provider whose answers are scripted per call: a response, or a thrown exception. */
    static final class ScriptedProvider implements ChatProvider, EmbeddingProvider {
        private final String id;
        private final Deque<Function<ChatRequest, Object>> script = new ArrayDeque<>();
        final List<ChatRequest> chatRequests = new CopyOnWriteArrayList<>();
        final List<EmbeddingRequest> embeddingRequests = new CopyOnWriteArrayList<>();
        int nativeDimensions = 4;

        ScriptedProvider(String id) {
            this.id = id;
        }

        ScriptedProvider answers(String text) {
            script.add(r -> new ChatResponse(null, r.model(), ChatMessage.assistant(text), FinishReason.STOP,
                    Usage.tokens(1000, 500)));
            return this;
        }

        /** Drops what is still planned, so the next call gets the default answer. */
        void reset() {
            script.clear();
        }

        ScriptedProvider fails(RuntimeException error) {
            script.add(r -> error);
            return this;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public ProviderCapabilities capabilities() {
            return new ProviderCapabilities(EnumSet.allOf(Capability.class));
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            chatRequests.add(request);
            Object next = script.isEmpty() ? new ChatResponse(null, request.model(), ChatMessage.assistant("default"),
                    FinishReason.STOP, Usage.tokens(10, 5)) : script.poll().apply(request);
            if (next instanceof RuntimeException e) {
                throw e;
            }
            return (ChatResponse) next;
        }

        @Override
        public Stream<ChatChunk> stream(ChatRequest request) {
            ChatResponse response = chat(request);
            return Stream.of(new ChatChunk.Token(response.message().content().substring(0, 2)),
                    new ChatChunk.Token(response.message().content().substring(2)),
                    new ChatChunk.Finished(FinishReason.STOP, response.usage()));
        }

        @Override
        public EmbeddingResponse embed(EmbeddingRequest request) {
            embeddingRequests.add(request);
            if (!script.isEmpty()) {
                Object next = script.poll().apply(null);
                if (next instanceof RuntimeException e) {
                    throw e;
                }
            }
            List<float[]> vectors = new ArrayList<>();
            for (String input : request.inputs()) {
                float[] v = new float[request.dimensions() != null ? request.dimensions() : nativeDimensions];
                v[0] = input.length();
                v[1] = 1;
                vectors.add(v);
            }
            return new EmbeddingResponse(request.model(), vectors, Usage.tokens(request.inputs().size() * 3, 0));
        }
    }

    static ModelSpec model(String provider, String id, double priceIn, double priceOut, Capability... capabilities) {
        Set<Capability> caps = capabilities.length == 0 ? EnumSet.of(Capability.CHAT, Capability.STREAMING)
                : EnumSet.of(capabilities[0], capabilities);
        return new ModelSpec(provider, id, null, caps, BigDecimal.valueOf(priceIn), BigDecimal.valueOf(priceOut), null,
                null, false, Map.of());
    }

    static RegisteredProvider registered(ScriptedProvider adapter, boolean enabled, ModelSpec... models) {
        return new RegisteredProvider(adapter.id(), "fake", enabled, enabled ? null : "no key", adapter, adapter,
                List.of(models));
    }

    static final class InMemoryLedger implements UsageLedger {
        final List<UsageRecord> records = new CopyOnWriteArrayList<>();

        @Override
        public void record(UsageRecord record) {
            records.add(record);
        }

        @Override
        public Spend spendSince(Instant start, UUID userId) {
            BigDecimal global = BigDecimal.ZERO;
            BigDecimal user = BigDecimal.ZERO;
            long calls = 0;
            for (UsageRecord r : records) {
                if (r.createdAt().isBefore(start)) {
                    continue;
                }
                global = global.add(r.costUsd());
                if (userId != null && userId.equals(r.userId())) {
                    user = user.add(r.costUsd());
                    if (r.outcome().equals("ok") && !r.cached()) {
                        calls++;
                    }
                }
            }
            return new Spend(global, user, calls);
        }

        @Override
        public List<UsageSummaryRow> summary(UUID userId, Instant since, ZoneId zone) {
            return List.of();
        }

        @Override
        public int deleteUser(UUID userId) {
            int before = records.size();
            records.removeIf(r -> userId.equals(r.userId()));
            return before - records.size();
        }
    }

    static final class InMemoryBudgets implements BudgetStore {
        final Map<String, Limit> limits = new HashMap<>();

        @Override
        public Optional<Limit> find(Scope scope, String subject) {
            return Optional.ofNullable(limits.get(scope + ":" + subject));
        }

        @Override
        public int deleteUser(String userId) {
            return limits.remove("USER:" + userId) == null ? 0 : 1;
        }
    }

    static final class InMemoryCache implements ResponseCache {
        final Map<String, CachedChat> chats = new LinkedHashMap<>();
        final Map<String, float[]> vectors = new LinkedHashMap<>();

        @Override
        public Optional<CachedChat> getChat(String key) {
            return Optional.ofNullable(chats.get(key));
        }

        @Override
        public void putChat(String key, CachedChat value, Duration ttl) {
            chats.put(key, value);
        }

        @Override
        public Map<String, float[]> getVectors(List<String> keys) {
            Map<String, float[]> found = new HashMap<>();
            keys.forEach(k -> {
                if (vectors.containsKey(k)) {
                    found.put(k, vectors.get(k));
                }
            });
            return found;
        }

        @Override
        public void putVectors(Map<String, float[]> values, Duration ttl) {
            vectors.putAll(values);
        }
    }

    /** Wires a router over the given providers with one route per entry. */
    static final class Harness {
        final InMemoryLedger ledger = new InMemoryLedger();
        final InMemoryBudgets budgets = new InMemoryBudgets();
        final InMemoryCache cache = new InMemoryCache();
        final SimpleMeterRegistry meters = new SimpleMeterRegistry();
        final CircuitBreakerRegistry breakers = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(4).minimumNumberOfCalls(2).failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMinutes(1)).build());
        final ProviderRegistry registry;
        final RoutingTable routes;
        final BudgetGuard budget;
        final Router router;
        final ChatService chat;
        final EmbeddingService embeddings;

        Harness(List<RegisteredProvider> providers, Map<String, List<String>> routeRefs, BudgetLimitsSpec limits) {
            registry = new ProviderRegistry(providers);
            Map<String, List<ModelRef>> parsed = new LinkedHashMap<>();
            routeRefs.forEach((k, v) -> parsed.put(k, v.stream().map(ModelRef::parse).toList()));
            routes = new RoutingTable(parsed);
            budget = new BudgetGuard(ledger, budgets, limits.toLimits(), CLOCK, Duration.ZERO);
            LlmMetrics metrics = new LlmMetrics(meters);
            router = new Router(registry, routes, budget, ledger, breakers, metrics, CLOCK);
            ChatSettings settings = new ChatSettings(true, Duration.ofHours(24), Duration.ofDays(30), 1024);
            chat = new ChatService(router, cache, metrics, settings);
            embeddings = new EmbeddingService(router, cache, metrics, settings);
        }
    }

    record BudgetLimitsSpec(Double globalUsd, Double userUsd, Integer userCalls) {
        static final BudgetLimitsSpec NONE = new BudgetLimitsSpec(null, null, null);

        com.jobradar.llmgateway.domain.BudgetLimits toLimits() {
            return new com.jobradar.llmgateway.domain.BudgetLimits(
                    globalUsd == null ? null : BigDecimal.valueOf(globalUsd),
                    userUsd == null ? null : BigDecimal.valueOf(userUsd), userCalls);
        }
    }
}
