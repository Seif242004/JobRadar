package com.jobradar.llmgateway.config;

import com.jobradar.llmgateway.application.BudgetGuard;
import com.jobradar.llmgateway.application.ChatService;
import com.jobradar.llmgateway.application.ChatSettings;
import com.jobradar.llmgateway.application.EmbeddingService;
import com.jobradar.llmgateway.application.LlmMetrics;
import com.jobradar.llmgateway.application.ModelCatalogService;
import com.jobradar.llmgateway.application.ProviderRegistry;
import com.jobradar.llmgateway.application.RegisteredProvider;
import com.jobradar.llmgateway.application.Router;
import com.jobradar.llmgateway.application.RoutingTable;
import com.jobradar.llmgateway.application.UsageQueryService;
import com.jobradar.llmgateway.application.UserErasureService;
import com.jobradar.llmgateway.application.port.BudgetStore;
import com.jobradar.llmgateway.application.port.ResponseCache;
import com.jobradar.llmgateway.application.port.UsageLedger;
import com.jobradar.llmgateway.domain.BudgetLimits;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.infra.cache.NoOpResponseCache;
import com.jobradar.llmgateway.infra.cache.RedisResponseCache;
import com.jobradar.llmgateway.infra.provider.mock.MockRule;
import com.jobradar.llmgateway.infra.provider.mock.MockScriptLoader;
import com.jobradar.starter.events.IdempotentConsumer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Wires the gateway: provider registry from configuration, routes, budgets, cache, router and use cases. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LlmProperties.class)
public class LlmConfiguration {

    private static final Logger log = LoggerFactory.getLogger(LlmConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ProviderRegistry providerRegistry(LlmProperties properties, JsonMapper json, ResourceLoader resources) {
        ProviderFactory factory = new ProviderFactory(json, () -> mockRules(properties, resources, json));
        List<RegisteredProvider> providers = factory.create(properties);
        providers.forEach(p -> log.info("LLM provider {} ({}): {}", p.id(), p.protocol(),
                p.enabled() ? "enabled, " + p.models().size() + " models" : "disabled, " + p.disabledReason()));
        return new ProviderRegistry(providers);
    }

    @Bean
    RoutingTable routingTable(LlmProperties properties, ProviderRegistry registry) {
        Map<String, List<ModelRef>> routes = new LinkedHashMap<>();
        properties.routes().forEach((profile, refs) -> {
            List<ModelRef> parsed = new ArrayList<>();
            for (String ref : refs) {
                ModelRef modelRef = ModelRef.parse(ref);
                // A typo in a route should stop the service at startup, not surface as a skipped candidate.
                if (registry.resolve(modelRef).isEmpty()) {
                    throw new IllegalStateException("jobradar.llm.routes." + profile + " refers to '" + ref
                            + "', which is not a model of a configured provider");
                }
                parsed.add(modelRef);
            }
            routes.put(profile, parsed);
        });
        return new RoutingTable(routes);
    }

    @Bean
    ResponseCache responseCache(LlmProperties properties, ObjectProvider<StringRedisTemplate> redis, JsonMapper json,
            Clock clock) {
        StringRedisTemplate template = redis.getIfAvailable();
        if (!properties.cache().enabled() || template == null) {
            return new NoOpResponseCache();
        }
        return new RedisResponseCache(template, json, clock);
    }

    @Bean
    LlmMetrics llmMetrics(ObjectProvider<MeterRegistry> registry) {
        return new LlmMetrics(registry.getIfAvailable(SimpleMeterRegistry::new));
    }

    @Bean
    BudgetGuard budgetGuard(UsageLedger ledger, BudgetStore store, LlmProperties properties, Clock clock) {
        LlmProperties.Budgets b = properties.budgets();
        return new BudgetGuard(ledger, store, new BudgetLimits(b.globalDailyUsd(), b.perUserDailyUsd(),
                b.perUserDailyCalls()), clock, b.spendCacheTtl());
    }

    @Bean
    Router router(ProviderRegistry registry, RoutingTable routes, BudgetGuard budget, UsageLedger ledger,
            ObjectProvider<CircuitBreakerRegistry> breakers, LlmMetrics metrics, Clock clock) {
        return new Router(registry, routes, budget, ledger, breakers.getIfAvailable(LlmConfiguration::defaultBreakers),
                metrics, clock);
    }

    @Bean
    ChatSettings chatSettings(LlmProperties properties) {
        return new ChatSettings(properties.cache().enabled(), properties.cache().ttl(), properties.cache().embeddingTtl(),
                properties.budgets().defaultMaxTokens());
    }

    @Bean
    ChatService chatService(Router router, ResponseCache cache, LlmMetrics metrics, ChatSettings settings) {
        return new ChatService(router, cache, metrics, settings);
    }

    @Bean
    EmbeddingService embeddingService(Router router, ResponseCache cache, LlmMetrics metrics, ChatSettings settings) {
        return new EmbeddingService(router, cache, metrics, settings);
    }

    @Bean
    ModelCatalogService modelCatalogService(ProviderRegistry registry, RoutingTable routes, Router router) {
        return new ModelCatalogService(registry, routes, router);
    }

    @Bean
    UsageQueryService usageQueryService(UsageLedger ledger, BudgetGuard budget) {
        return new UsageQueryService(ledger, budget);
    }

    @Bean
    UserErasureService userErasureService(UsageLedger ledger, BudgetStore store, IdempotentConsumer idempotency) {
        return new UserErasureService(ledger, store, idempotency);
    }

    /** Streams run on their own virtual threads so a slow model never holds a servlet thread. */
    @Bean(destroyMethod = "close")
    ExecutorService llmStreamExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** Used only when Resilience4j's Boot auto-configuration is absent; production config lives in application.yml. */
    static CircuitBreakerRegistry defaultBreakers() {
        return CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(20)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
    }

    private static List<MockRule> mockRules(LlmProperties properties, ResourceLoader resources, JsonMapper json) {
        List<MockRule> rules = new ArrayList<>();
        for (LlmProperties.MockRuleProperties r : properties.mock().rules()) {
            rules.add(MockScriptLoader.rule(r.when(), r.reply(), r.toolCall() == null ? null : r.toolCall().name(),
                    r.toolCall() == null ? null : r.toolCall().arguments(), json));
        }
        rules.addAll(MockScriptLoader.load(resources, properties.mock().script(), json));
        return rules;
    }
}
