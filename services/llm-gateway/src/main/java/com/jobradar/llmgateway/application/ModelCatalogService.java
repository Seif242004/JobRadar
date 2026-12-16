package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ModelSpec;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Read model for {@code GET /v1/models}: providers, whether they can be called now, and their catalog. */
public class ModelCatalogService {

    public record ModelView(String id, String alias, Set<Capability> capabilities, BigDecimal priceIn,
            BigDecimal priceOut, Integer context, Integer dimensions, boolean free) {}

    public record ProviderView(String id, String protocol, boolean enabled, String disabledReason, String circuit,
            List<ModelView> models) {}

    public record Catalog(List<ProviderView> providers, Map<String, List<String>> routes) {}

    private final ProviderRegistry registry;
    private final RoutingTable routes;
    private final Router router;

    public ModelCatalogService(ProviderRegistry registry, RoutingTable routes, Router router) {
        this.registry = registry;
        this.routes = routes;
        this.router = router;
    }

    public Catalog catalog() {
        List<ProviderView> providers = registry.all().stream()
                .map(p -> new ProviderView(p.id(), p.protocol(), p.enabled(), p.disabledReason(),
                        router.breaker(p.id()).getState().name(), p.models().stream().map(ModelCatalogService::view).toList()))
                .toList();
        Map<String, List<String>> routeView = new TreeMap<>();
        routes.all().forEach((profile, refs) -> routeView.put(profile, refs.stream().map(ModelRef::toString).toList()));
        return new Catalog(providers, routeView);
    }

    private static ModelView view(ModelSpec m) {
        return new ModelView(m.id(), m.alias(), m.capabilities(), m.priceIn(), m.priceOut(), m.context(), m.dimensions(),
                m.isFree());
    }
}
