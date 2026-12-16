package com.jobradar.llmgateway.infra.provider;

import com.jobradar.llmgateway.domain.ModelSpec;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Everything an adapter instance needs about one configured provider.
 *
 * @param options protocol-specific switches (for OpenAI-compatible providers: {@code auth},
 *                {@code api-version}, {@code deployment-path}, {@code json-mode}, {@code stream-usage},
 *                {@code max-tokens-field}; for Anthropic: {@code version})
 */
public record ProviderSettings(String id, String protocol, String baseUrl, String apiKey, Map<String, String> headers,
        Map<String, String> options, Duration timeout, List<ModelSpec> models) {

    public ProviderSettings {
        baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        apiKey = apiKey == null ? "" : apiKey.trim();
        headers = headers == null ? Map.of() : Map.copyOf(headers);
        options = options == null ? Map.of() : Map.copyOf(options);
        timeout = timeout == null ? Duration.ofSeconds(60) : timeout;
        models = models == null ? List.of() : List.copyOf(models);
    }

    public String option(String key, String defaultValue) {
        String value = options.get(key);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    public boolean flag(String key, boolean defaultValue) {
        return Boolean.parseBoolean(option(key, Boolean.toString(defaultValue)));
    }

    public boolean hasKey() {
        return !apiKey.isEmpty();
    }

    /** Provider-specific body fields configured for a model (empty when none). */
    public Map<String, Object> extraBody(String modelId) {
        return models.stream().filter(m -> m.id().equals(modelId)).findFirst().map(ModelSpec::extraBody).orElse(Map.of());
    }

    public String url(String path) {
        return baseUrl + path;
    }
}
