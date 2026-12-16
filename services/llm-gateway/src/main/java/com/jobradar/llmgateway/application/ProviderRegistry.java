package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ModelSpec;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** All configured providers, in configuration order. */
public class ProviderRegistry {

    private final Map<String, RegisteredProvider> providers = new LinkedHashMap<>();

    public ProviderRegistry(Collection<RegisteredProvider> providers) {
        providers.forEach(p -> this.providers.put(p.id(), p));
    }

    public Optional<RegisteredProvider> find(String id) {
        return Optional.ofNullable(providers.get(id));
    }

    public Optional<ModelSpec> resolve(ModelRef ref) {
        return find(ref.provider()).flatMap(p -> p.model(ref.model()));
    }

    public Collection<RegisteredProvider> all() {
        return providers.values();
    }
}
