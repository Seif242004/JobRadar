package com.jobradar.llmgateway.config;

import com.jobradar.llmgateway.domain.Capability;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code jobradar.llm.*}: the provider catalog, routes, budgets and cache.
 *
 * @param allowMock      whether the deterministic mock provider may serve requests (true locally and in CI,
 *                       false in the {@code prod} profile so a misconfigured production never answers with
 *                       mock text)
 * @param defaultTimeout per-call timeout for providers that set none
 * @param providers      provider id to settings; order is kept for {@code GET /v1/models}
 * @param routes         task profile to ordered {@code provider/model} candidates
 */
@ConfigurationProperties("jobradar.llm")
public record LlmProperties(@DefaultValue("true") boolean allowMock, @DefaultValue("60s") Duration defaultTimeout,
        Map<String, Provider> providers, Map<String, List<String>> routes, @DefaultValue Budgets budgets,
        @DefaultValue Cache cache, @DefaultValue Mock mock) {

    public LlmProperties {
        providers = providers == null ? Map.of() : new LinkedHashMap<>(providers);
        routes = routes == null ? Map.of() : new LinkedHashMap<>(routes);
    }

    /**
     * @param protocol    wire protocol: {@code openai}, {@code anthropic}, {@code gemini}, {@code cohere},
     *                    {@code ollama} or {@code mock}
     * @param enabled     false switches a provider off; when unset it is on once its key (and base URL) exist
     * @param baseUrl     API root, for example {@code https://api.groq.com/openai/v1}
     * @param apiKey      from an environment variable, never committed
     * @param requiresKey false for local servers (Ollama, vLLM, LM Studio) that need no key
     * @param timeout     per-call timeout; defaults to {@code default-timeout}
     * @param headers     extra headers (OpenRouter's attribution headers, for example)
     * @param options     protocol-specific switches, see each adapter's documentation
     */
    public record Provider(String protocol, Boolean enabled, String baseUrl, String apiKey,
            @DefaultValue("true") boolean requiresKey, Duration timeout, Map<String, String> headers,
            Map<String, String> options, List<Model> models) {

        public Provider {
            headers = headers == null ? Map.of() : headers;
            options = options == null ? Map.of() : options;
            models = models == null ? List.of() : models;
        }
    }

    /**
     * @param priceIn  USD per one million input tokens
     * @param priceOut USD per one million output tokens
     */
    public record Model(String id, String alias, Set<Capability> capabilities, BigDecimal priceIn, BigDecimal priceOut,
            Integer context, Integer dimensions, boolean requestDimensions, Map<String, Object> extraBody) {}

    /** Null caps are unlimited. */
    public record Budgets(BigDecimal globalDailyUsd, BigDecimal perUserDailyUsd, Integer perUserDailyCalls,
            @DefaultValue("5s") Duration spendCacheTtl, @DefaultValue("1024") int defaultMaxTokens) {}

    public record Cache(@DefaultValue("true") boolean enabled, @DefaultValue("24h") Duration ttl,
            @DefaultValue("30d") Duration embeddingTtl) {}

    /**
     * @param script classpath or file location of a YAML file with scripted rules
     * @param rules  extra rules from configuration, tried before the script's
     */
    public record Mock(@DefaultValue("classpath:llm/mock-script.yml") String script, List<MockRuleProperties> rules) {
        public Mock {
            rules = rules == null ? List.of() : rules;
        }
    }

    public record MockRuleProperties(String when, String reply, MockToolCall toolCall) {}

    public record MockToolCall(String name, Map<String, Object> arguments) {}
}
