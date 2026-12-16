package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.ModelRef;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Task profiles ({@code fast}, {@code smart}, {@code cheap}, {@code local}, {@code embedding}) mapped to
 * ordered candidate lists. Callers ask for a profile, not a model, so the operator can swap models without
 * touching any calling service.
 */
public class RoutingTable {

    private final Map<String, List<ModelRef>> routes = new LinkedHashMap<>();

    public RoutingTable(Map<String, List<ModelRef>> routes) {
        routes.forEach((profile, refs) -> this.routes.put(profile, List.copyOf(refs)));
    }

    public Optional<List<ModelRef>> route(String profile) {
        return Optional.ofNullable(routes.get(profile));
    }

    public Map<String, List<ModelRef>> all() {
        return Map.copyOf(routes);
    }
}
