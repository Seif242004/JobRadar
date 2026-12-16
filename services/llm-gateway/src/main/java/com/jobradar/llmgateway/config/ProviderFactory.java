package com.jobradar.llmgateway.config;

import com.jobradar.llmgateway.application.RegisteredProvider;
import com.jobradar.llmgateway.application.port.ChatProvider;
import com.jobradar.llmgateway.application.port.EmbeddingProvider;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ModelSpec;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import com.jobradar.llmgateway.infra.provider.anthropic.AnthropicProvider;
import com.jobradar.llmgateway.infra.provider.cohere.CohereProvider;
import com.jobradar.llmgateway.infra.provider.gemini.GeminiProvider;
import com.jobradar.llmgateway.infra.provider.mock.MockProvider;
import com.jobradar.llmgateway.infra.provider.mock.MockRule;
import com.jobradar.llmgateway.infra.provider.ollama.OllamaProvider;
import com.jobradar.llmgateway.infra.provider.openai.OpenAiCompatibleProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns {@link LlmProperties} into registered providers: one adapter instance per configured provider,
 * chosen by its protocol, and an enabled flag derived from what is configured. Adding a provider that
 * speaks a known protocol is configuration only.
 */
public class ProviderFactory {

    private final JsonMapper json;
    private final Supplier<List<MockRule>> mockRules;

    public ProviderFactory(JsonMapper json, Supplier<List<MockRule>> mockRules) {
        this.json = json;
        this.mockRules = mockRules;
    }

    public List<RegisteredProvider> create(LlmProperties properties) {
        List<RegisteredProvider> registered = new ArrayList<>();
        properties.providers().forEach((id, p) -> registered.add(create(id, p, properties)));
        return registered;
    }

    RegisteredProvider create(String id, LlmProperties.Provider p, LlmProperties properties) {
        String protocol = p.protocol() == null ? "" : p.protocol().trim().toLowerCase(Locale.ROOT);
        List<ModelSpec> models = p.models().stream().map(m -> spec(id, m)).toList();
        ProviderSettings settings = new ProviderSettings(id, protocol, p.baseUrl(), p.apiKey(), p.headers(), p.options(),
                p.timeout() != null ? p.timeout() : properties.defaultTimeout(), models);
        String disabledReason = disabledReason(protocol, p, settings, properties.allowMock());
        return switch (protocol) {
            case "openai" -> both(id, protocol, disabledReason, new OpenAiCompatibleProvider(settings, json), models);
            case "anthropic" -> new RegisteredProvider(id, protocol, disabledReason == null, disabledReason,
                    new AnthropicProvider(settings, json), null, models);
            case "gemini" -> both(id, protocol, disabledReason, new GeminiProvider(settings, json), models);
            case "cohere" -> both(id, protocol, disabledReason, new CohereProvider(settings, json), models);
            case "ollama" -> both(id, protocol, disabledReason, new OllamaProvider(settings, json), models);
            case "mock" -> both(id, protocol, disabledReason, new MockProvider(settings, json, mockRules.get()), models);
            default -> throw new IllegalStateException("jobradar.llm.providers." + id + ".protocol must be one of "
                    + "openai, anthropic, gemini, cohere, ollama, mock (was '" + p.protocol() + "')");
        };
    }

    private static <T extends ChatProvider & EmbeddingProvider> RegisteredProvider both(String id, String protocol,
            String disabledReason, T adapter, List<ModelSpec> models) {
        return new RegisteredProvider(id, protocol, disabledReason == null, disabledReason, adapter, adapter, models);
    }

    /** Null when the provider may be called; otherwise why not, shown in {@code GET /v1/models}. */
    static String disabledReason(String protocol, LlmProperties.Provider p, ProviderSettings settings, boolean allowMock) {
        if (Boolean.FALSE.equals(p.enabled())) {
            return "disabled in configuration";
        }
        if ("mock".equals(protocol)) {
            return allowMock ? null : "mock provider not allowed (jobradar.llm.allow-mock=false)";
        }
        if (settings.baseUrl().isBlank()) {
            return "no base URL configured";
        }
        if (p.requiresKey() && !settings.hasKey()) {
            return "no API key configured";
        }
        return null;
    }

    static ModelSpec spec(String provider, LlmProperties.Model m) {
        if (m.id() == null || m.id().isBlank()) {
            throw new IllegalStateException("every model of provider '" + provider + "' needs an id");
        }
        return new ModelSpec(provider, m.id().trim(), m.alias() == null || m.alias().isBlank() ? null : m.alias().trim(),
                m.capabilities() == null ? java.util.Set.of(Capability.CHAT) : m.capabilities(), m.priceIn(), m.priceOut(),
                m.context(), m.dimensions(), m.requestDimensions(),
                m.extraBody() == null ? Map.of() : m.extraBody());
    }
}
