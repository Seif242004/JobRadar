package com.jobradar.llmgateway.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.application.port.UsageLedger;
import com.jobradar.llmgateway.application.port.UsageRecord;
import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.Usage;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Walks a profile's candidates in order and returns the first answer.
 *
 * <p>A candidate is skipped (without a call) when its provider is disabled, it lacks a capability the
 * request needs, the budget does not allow it, or its provider's circuit breaker is open. A call that fails
 * with a retryable error (rate limit, 5xx, timeout, connection error, auth or unknown model at that
 * provider) is recorded and the next candidate is tried; a bad request fails fast, because every provider
 * would reject it. Embeddings are the exception: they are plain texts every model takes, so a rejection is about
 * that model, and a posting left without a vector would lose its fit. Every real attempt is written to the usage
 * ledger and every considered candidate is returned to the caller.
 *
 * <p>A model its provider no longer has (HTTP 404 or 410) is left out for {@link #GONE_FOR} and does not count
 * against the breaker: one retired model must not stop the provider's other models.
 */
public class Router {

    private static final Logger log = LoggerFactory.getLogger(Router.class);

    /** How long a model the provider no longer has is left out before it is asked for once more. */
    static final Duration GONE_FOR = Duration.ofHours(1);

    private static final String GONE = "model_gone";

    private final ProviderRegistry registry;
    private final RoutingTable routes;
    private final BudgetGuard budget;
    private final UsageLedger ledger;
    private final CircuitBreakerRegistry breakers;
    private final LlmMetrics metrics;
    private final Clock clock;
    /** Models their provider answered 404 or 410 for, and until when they are left out. */
    private final Map<ModelRef, Instant> gone = new ConcurrentHashMap<>();

    public Router(ProviderRegistry registry, RoutingTable routes, BudgetGuard budget, UsageLedger ledger,
            CircuitBreakerRegistry breakers, LlmMetrics metrics, Clock clock) {
        this.registry = registry;
        this.routes = routes;
        this.budget = budget;
        this.ledger = ledger;
        this.breakers = breakers;
        this.metrics = metrics;
        this.clock = clock;
    }

    /** What one candidate produced. {@code cached} answers skip the provider, the circuit breaker and the budget. */
    public record Served<T>(T value, Usage tokens, boolean cached) {

        public static <T> Served<T> fresh(T value, Usage tokens) {
            return new Served<>(value, tokens, false);
        }

        public static <T> Served<T> fromCache(T value, Usage tokens) {
            return new Served<>(value, tokens, true);
        }
    }

    /** Calls one candidate; throws {@link ProviderException} on failure. */
    @FunctionalInterface
    public interface Call<T> {
        Served<T> invoke(Candidate candidate);
    }

    /**
     * The routing outcome.
     *
     * @param usage      tokens with their cost (zero cost for cache hits); for deferred results, the usage is
     *                   only known when the {@link Completion} is told
     * @param completion non-null only for {@link #routeDeferred}: report the end of a stream through it
     */
    public record Routed<T>(T value, Candidate candidate, Usage usage, List<Attempt> attempts, boolean cached,
            Completion completion) {}

    /** Finishes a deferred (streamed) call: records the ledger row and tells the circuit breaker. */
    public interface Completion {
        Usage succeeded(Usage tokens);

        void failed(Throwable error);
    }

    public List<Candidate> candidates(String profile) {
        if (profile == null || profile.isBlank()) {
            throw LlmGatewayException.invalidRequest("profile is required");
        }
        String name = profile.trim();
        Optional<List<ModelRef>> route = routes.route(name);
        List<ModelRef> refs;
        if (route.isPresent()) {
            refs = route.get();
        } else if (ModelRef.looksLikeRef(name)) {
            ModelRef pinned = ModelRef.parse(name);
            if (registry.resolve(pinned).isEmpty()) {
                throw LlmGatewayException.invalidRequest("unknown model '" + name + "'");
            }
            refs = List.of(pinned);
        } else {
            throw LlmGatewayException.invalidRequest("unknown profile '" + name + "' (known: "
                    + String.join(", ", routes.all().keySet()) + ", or provider/model)");
        }
        List<Candidate> candidates = new ArrayList<>(refs.size());
        for (ModelRef ref : refs) {
            RegisteredProvider provider = registry.find(ref.provider()).orElse(null);
            candidates.add(new Candidate(ref, provider, provider == null ? null : provider.model(ref.model()).orElse(null)));
        }
        return candidates;
    }

    public <T> Routed<T> route(RouteSpec spec, Call<T> call, Function<Candidate, Optional<Served<T>>> cacheLookup) {
        return walk(spec, call, cacheLookup, false);
    }

    /**
     * Like {@link #route} for streams: success is only known when the stream ends, so the ledger row and
     * the circuit breaker are updated through the returned {@link Completion}.
     */
    public <T> Routed<T> routeDeferred(RouteSpec spec, Call<T> call) {
        return walk(spec, call, c -> Optional.empty(), true);
    }

    private <T> Routed<T> walk(RouteSpec spec, Call<T> call, Function<Candidate, Optional<Served<T>>> cacheLookup,
            boolean deferred) {
        List<Attempt> attempts = new ArrayList<>();
        int budgetBlocked = 0;
        int called = 0;
        for (Candidate candidate : candidates(spec.profile())) {
            Optional<String> skip = skipReason(candidate, spec);
            if (skip.isPresent()) {
                attempts.add(skipped(candidate, skip.get()));
                continue;
            }
            if (isGone(candidate)) {
                attempts.add(skipped(candidate, GONE));
                continue;
            }
            Optional<Served<T>> hit = cacheLookup.apply(candidate);
            if (hit.isPresent()) {
                Usage usage = hit.get().tokens().withCost(BigDecimal.ZERO);
                writeLedger(spec, candidate.wireRef(), usage, 0, Attempt.Outcome.OK, true);
                attempts.add(new Attempt(candidate.provider().id(), candidate.model().id(), Attempt.Outcome.OK, "cached", 0));
                return new Routed<>(hit.get().value(), candidate, usage, attempts, true, null);
            }
            if (!budget.allows(candidate.model(), spec.estimatedCost().apply(candidate.model()), spec.userId())) {
                budgetBlocked++;
                attempts.add(skipped(candidate, "budget"));
                continue;
            }
            CircuitBreaker breaker = breaker(candidate.provider().id(), spec.required());
            if (!breaker.tryAcquirePermission()) {
                attempts.add(skipped(candidate, "circuit_open"));
                continue;
            }
            called++;
            long started = System.nanoTime();
            try {
                Served<T> served = call.invoke(candidate);
                long latencyMs = elapsedMs(started);
                if (deferred) {
                    attempts.add(new Attempt(candidate.provider().id(), candidate.model().id(), Attempt.Outcome.OK, null, latencyMs));
                    return new Routed<>(served.value(), candidate, null, attempts, false,
                            completion(spec, candidate, breaker, started));
                }
                breaker.onSuccess(latencyMs, TimeUnit.MILLISECONDS);
                Usage usage = priced(candidate, served.tokens());
                record(spec, candidate, usage, latencyMs, Attempt.Outcome.OK);
                attempts.add(new Attempt(candidate.provider().id(), candidate.model().id(), Attempt.Outcome.OK, null, latencyMs));
                return new Routed<>(served.value(), candidate, usage, attempts, false, null);
            } catch (ProviderException e) {
                long latencyMs = elapsedMs(started);
                record(spec, candidate, Usage.ZERO, latencyMs, e.outcome());
                attempts.add(new Attempt(candidate.provider().id(), candidate.model().id(), e.outcome(), e.reason(), latencyMs));
                if (!e.retryable()) {
                    // The provider is healthy; the request is wrong. Do not count it against the breaker.
                    breaker.onSuccess(latencyMs, TimeUnit.MILLISECONDS);
                    log.warn("LLM candidate rejected the request: provider={} model={} reason={} about={}",
                            candidate.provider().id(), candidate.model().id(), e.reason(), e.about());
                    if (spec.required().contains(Capability.EMBEDDING)) {
                        continue;
                    }
                    throw LlmGatewayException.invalidRequest(e.getMessage(), attempts);
                }
                if (e.kind() == ProviderException.Kind.NOT_FOUND) {
                    // The provider answered; it is this model that is gone.
                    breaker.onSuccess(latencyMs, TimeUnit.MILLISECONDS);
                    gone.put(candidate.wireRef(), clock.instant().plus(GONE_FOR));
                } else {
                    breaker.onError(latencyMs, TimeUnit.MILLISECONDS, e);
                }
                log.warn("LLM candidate failed, trying the next one: provider={} model={} reason={} about={}",
                        candidate.provider().id(), candidate.model().id(), e.reason(), e.about());
            } catch (RuntimeException e) {
                // An adapter bug or an unparseable answer: treat like a provider error and move on.
                long latencyMs = elapsedMs(started);
                breaker.onError(latencyMs, TimeUnit.MILLISECONDS, e);
                record(spec, candidate, Usage.ZERO, latencyMs, Attempt.Outcome.ERROR);
                attempts.add(new Attempt(candidate.provider().id(), candidate.model().id(), Attempt.Outcome.ERROR,
                        "unexpected", latencyMs));
                log.warn("LLM candidate failed unexpectedly: provider={} model={}", candidate.provider().id(),
                        candidate.model().id(), e);
            }
        }
        if (called == 0 && budgetBlocked > 0) {
            throw LlmGatewayException.budgetExhausted(attempts);
        }
        if (called == 0 && attempts.stream().noneMatch(a -> "circuit_open".equals(a.reason()) || GONE.equals(a.reason()))) {
            throw LlmGatewayException.noModelSetUp(attempts);
        }
        throw LlmGatewayException.noProviderAvailable(attempts);
    }

    private boolean isGone(Candidate candidate) {
        Instant until = gone.get(candidate.wireRef());
        if (until == null) {
            return false;
        }
        if (clock.instant().isBefore(until)) {
            return true;
        }
        gone.remove(candidate.wireRef(), until);
        return false;
    }

    private Optional<String> skipReason(Candidate candidate, RouteSpec spec) {
        if (!candidate.known()) {
            return Optional.of("unknown_model");
        }
        if (!candidate.provider().enabled()) {
            return Optional.of("disabled");
        }
        for (Capability capability : spec.required()) {
            if (!candidate.provider().supports(candidate.model(), capability)) {
                return Optional.of("missing_" + capability.wire());
            }
        }
        return Optional.empty();
    }

    private Completion completion(RouteSpec spec, Candidate candidate, CircuitBreaker breaker, long started) {
        AtomicBoolean done = new AtomicBoolean();
        return new Completion() {
            @Override
            public Usage succeeded(Usage tokens) {
                long latencyMs = elapsedMs(started);
                Usage usage = priced(candidate, tokens);
                if (done.compareAndSet(false, true)) {
                    breaker.onSuccess(latencyMs, TimeUnit.MILLISECONDS);
                    record(spec, candidate, usage, latencyMs, Attempt.Outcome.OK);
                }
                return usage;
            }

            @Override
            public void failed(Throwable error) {
                if (done.compareAndSet(false, true)) {
                    long latencyMs = elapsedMs(started);
                    Attempt.Outcome outcome = error instanceof ProviderException pe ? pe.outcome() : Attempt.Outcome.ERROR;
                    breaker.onError(latencyMs, TimeUnit.MILLISECONDS, error);
                    record(spec, candidate, Usage.ZERO, latencyMs, outcome);
                }
            }
        };
    }

    private Usage priced(Candidate candidate, Usage tokens) {
        Usage t = tokens == null ? Usage.ZERO : tokens;
        return t.withCost(candidate.model().cost(t.inputTokens(), t.outputTokens()));
    }

    private void record(RouteSpec spec, Candidate candidate, Usage usage, long latencyMs, Attempt.Outcome outcome) {
        metrics.attempt(candidate.wireRef(), outcome, Duration.ofMillis(latencyMs));
        if (outcome == Attempt.Outcome.OK) {
            metrics.usage(candidate.wireRef(), usage);
        }
        writeLedger(spec, candidate.wireRef(), usage, latencyMs, outcome, false);
    }

    /**
     * Records an answer served from the response cache: no provider was called, so it costs nothing and
     * does not count against the call cap, but it still shows in the user's usage.
     */
    public void recordCacheHit(RouteSpec spec, ModelRef servedBy, Usage tokens) {
        writeLedger(spec, servedBy, tokens.withCost(BigDecimal.ZERO), 0, Attempt.Outcome.OK, true);
    }

    private void writeLedger(RouteSpec spec, ModelRef ref, Usage usage, long latencyMs, Attempt.Outcome outcome,
            boolean cached) {
        boolean countsAsCall = outcome == Attempt.Outcome.OK && !cached;
        try {
            ledger.record(new UsageRecord(UuidV7.next(), spec.userId(), spec.purpose(), ref.provider(), ref.model(),
                    spec.profile().trim().toLowerCase(Locale.ROOT), usage.inputTokens(), usage.outputTokens(),
                    usage.costUsd(), latencyMs, outcome.wire(), cached, clock.instant()));
        } catch (RuntimeException e) {
            // Losing a ledger row is better than failing a call the user already waited for.
            log.error("Could not write the usage ledger row: provider={} model={}", forLog(ref.provider()), forLog(ref.model()), e);
        }
        budget.recorded(spec.userId(), usage.costUsd(), countsAsCall);
    }

    private Attempt skipped(Candidate candidate, String reason) {
        metrics.attempt(candidate.wireRef(), Attempt.Outcome.SKIPPED, Duration.ZERO);
        return Attempt.skipped(candidate.wireRef(), reason);
    }

    /** The breaker of a provider's chat models. */
    public CircuitBreaker breaker(String providerId) {
        return breaker(providerId, Set.of(Capability.CHAT));
    }

    /**
     * Chat and embeddings of one provider fail apart: an embedding model that was taken down must not stop the
     * chat models beside it, which the shared breaker did for as long as postings were being embedded.
     */
    CircuitBreaker breaker(String providerId, Set<Capability> required) {
        return breakers.circuitBreaker("llm-" + providerId + (required.contains(Capability.EMBEDDING) ? "-embedding" : ""));
    }

    private static long elapsedMs(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    /** A caller can name the model, so line breaks are taken out before it reaches a log line. */
    private static String forLog(String value) {
        return value == null ? null : value.replace('\n', '_').replace('\r', '_');
    }
}
