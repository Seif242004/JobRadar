package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.application.port.ResponseCache;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ContactDetails;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;
import com.jobradar.llmgateway.domain.TokenEstimator;
import com.jobradar.llmgateway.domain.Usage;
import com.jobradar.llmgateway.domain.VectorFitter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Embeddings with a per-text cache. The cache is keyed by the concrete model as well as the text, because
 * vectors from different models live in different spaces and must never be mixed: a text cached from
 * model A is not a hit when the router ends up on model B.
 */
public class EmbeddingService {

    static final int MAX_INPUTS = 256;
    static final int MAX_DIMENSIONS = 8192;

    private final Router router;
    private final ResponseCache cache;
    private final LlmMetrics metrics;
    private final ChatSettings settings;

    public EmbeddingService(Router router, ResponseCache cache, LlmMetrics metrics, ChatSettings settings) {
        this.router = router;
        this.cache = cache;
        this.metrics = metrics;
        this.settings = settings;
    }

    public EmbeddingResult embed(EmbedCommand command) {
        List<String> received = command.inputs() == null ? List.of() : command.inputs();
        if (received.isEmpty() || received.size() > MAX_INPUTS) {
            throw LlmGatewayException.invalidRequest("inputs must hold between 1 and " + MAX_INPUTS + " texts");
        }
        if (received.stream().anyMatch(t -> t == null || t.isBlank())) {
            throw LlmGatewayException.invalidRequest("inputs must not contain blank texts");
        }
        // Contact details say nothing about fit, and the provider may log what it receives.
        List<String> inputs = received.stream().map(ContactDetails::hide).toList();
        int dimensions = command.dimensions() <= 0 ? EmbedCommand.DEFAULT_DIMENSIONS : command.dimensions();
        if (dimensions > MAX_DIMENSIONS) {
            throw LlmGatewayException.invalidRequest("dimensions must be at most " + MAX_DIMENSIONS);
        }
        int chars = inputs.stream().mapToInt(String::length).sum();
        RouteSpec spec = new RouteSpec(command.profile(), command.userId(), command.purpose(),
                Set.of(Capability.EMBEDDING), model -> model.cost(TokenEstimator.estimateChars(chars), 0));

        Router.Routed<List<float[]>> routed = router.route(spec,
                candidate -> embedMisses(candidate, inputs, dimensions),
                candidate -> allCached(candidate, inputs, dimensions));
        return new EmbeddingResult(routed.candidate().provider().id(), routed.candidate().model().id(), dimensions,
                routed.value(), routed.usage(), routed.attempts(), routed.cached());
    }

    private Optional<Router.Served<List<float[]>>> allCached(Candidate candidate, List<String> inputs, int dimensions) {
        if (!settings.cacheEnabled()) {
            return Optional.empty();
        }
        List<String> keys = keys(candidate, inputs, dimensions);
        Map<String, float[]> hits = cache.getVectors(keys);
        boolean all = keys.stream().allMatch(hits::containsKey);
        metrics.cache("embedding", all);
        if (!all) {
            return Optional.empty();
        }
        List<float[]> vectors = keys.stream().map(hits::get).toList();
        return Optional.of(Router.Served.fromCache(vectors,
                Usage.tokens(TokenEstimator.estimateChars(inputs.stream().mapToInt(String::length).sum()), 0)));
    }

    private Router.Served<List<float[]>> embedMisses(Candidate candidate, List<String> inputs, int dimensions) {
        List<String> keys = keys(candidate, inputs, dimensions);
        Map<String, float[]> known = settings.cacheEnabled() ? new LinkedHashMap<>(cache.getVectors(keys))
                : new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            if (!known.containsKey(keys.get(i)) && !missing.contains(inputs.get(i))) {
                missing.add(inputs.get(i));
            }
        }
        EmbeddingRequest request = new EmbeddingRequest(candidate.model().id(), missing,
                candidate.model().requestDimensions() ? dimensions : null);
        EmbeddingResponse response = candidate.provider().embeddings().embed(request);
        if (response.vectors().size() != missing.size()) {
            throw ProviderException.protocol(candidate.provider().id(),
                    "expected " + missing.size() + " vectors, got " + response.vectors().size());
        }
        Map<String, float[]> fresh = new LinkedHashMap<>();
        for (int i = 0; i < missing.size(); i++) {
            fresh.put(CacheKeys.embeddingKey(candidate.model().ref(), dimensions, missing.get(i)),
                    VectorFitter.fit(response.vectors().get(i), dimensions));
        }
        if (settings.cacheEnabled()) {
            cache.putVectors(fresh, settings.embeddingTtl());
        }
        known.putAll(fresh);
        List<float[]> vectors = keys.stream().map(known::get).toList();
        Usage tokens = response.usage().inputTokens() > 0 ? response.usage()
                : Usage.tokens(TokenEstimator.estimateChars(missing.stream().mapToInt(String::length).sum()), 0);
        return Router.Served.fresh(vectors, tokens);
    }

    private static List<String> keys(Candidate candidate, List<String> inputs, int dimensions) {
        return inputs.stream().map(t -> CacheKeys.embeddingKey(candidate.model().ref(), dimensions, t)).toList();
    }
}
