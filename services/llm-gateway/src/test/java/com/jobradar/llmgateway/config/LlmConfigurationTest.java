package com.jobradar.llmgateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.llmgateway.application.ProviderRegistry;
import com.jobradar.llmgateway.application.RegisteredProvider;
import com.jobradar.llmgateway.application.RoutingTable;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ModelSpec;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.json.JsonMapper;

/** Binds the real application.yml, so a broken provider catalogue or route fails the build, not the deploy. */
class LlmConfigurationTest {

    private final LlmConfiguration configuration = new LlmConfiguration();
    private final JsonMapper json = JsonMapper.builder().build();

    private static LlmProperties bind(boolean prod, Map<String, Object> env) throws IOException {
        List<PropertySource<?>> documents = new YamlPropertySourceLoader().load("application",
                new ClassPathResource("application.yml"));
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("env", env));
        for (PropertySource<?> document : documents) {
            boolean prodDocument = "prod".equals(document.getProperty("spring.config.activate.on-profile"));
            if (!prodDocument || prod) {
                environment.getPropertySources().addAfter("env", document);
            }
        }
        return Binder.get(environment).bind("jobradar.llm", LlmProperties.class).get();
    }

    private ProviderRegistry registry(LlmProperties properties) {
        return configuration.providerRegistry(properties, json, new DefaultResourceLoader());
    }

    @Test
    void withoutCredentialsOnlyTheMockIsEnabledAndEveryRouteResolves() throws IOException {
        LlmProperties properties = bind(false, Map.of());
        ProviderRegistry registry = registry(properties);
        RoutingTable routes = configuration.routingTable(properties, registry);

        assertThat(registry.all()).extracting(RegisteredProvider::id).contains("nvidia", "groq", "gemini",
                "openrouter", "openai", "azure-openai", "anthropic", "mistral", "deepseek", "xai", "together",
                "fireworks", "perplexity", "cerebras", "cohere", "ollama", "vllm", "lmstudio", "mock");
        assertThat(registry.all()).filteredOn(RegisteredProvider::enabled).extracting(RegisteredProvider::id)
                .containsExactly("mock");
        assertThat(routes.all()).containsKeys("smart", "fast", "cheap", "local", "embedding", "assistant");
        routes.all().forEach((profile, candidates) -> {
            if (profile.equals("assistant")) {
                // The copilot's route never ends in the mock: no key means "no model", not an echo.
                assertThat(candidates).noneMatch(c -> c.provider().equals("mock"));
            } else {
                assertThat(candidates).last().isEqualTo(ModelRef.parse(
                        profile.equals("embedding") ? "mock/embed" : "mock/echo"));
            }
        });
    }

    @Test
    void anApiKeyFromTheEnvironmentEnablesAProvider() throws IOException {
        ProviderRegistry registry = registry(bind(false, Map.of("NVIDIA_API_KEY", "k", "OLLAMA_BASE_URL",
                "http://localhost:11434")));

        assertThat(registry.find("nvidia")).hasValueSatisfying(p -> assertThat(p.enabled()).isTrue());
        assertThat(registry.find("ollama")).hasValueSatisfying(p -> assertThat(p.enabled()).isTrue());
        assertThat(registry.find("groq")).hasValueSatisfying(p -> assertThat(p.disabledReason()).contains("API key"));
    }

    @Test
    void nestedExtraBodyAndEmbeddingDimensionsBind() throws IOException {
        ProviderRegistry registry = registry(bind(false, Map.of()));
        ModelSpec embed = registry.resolve(ModelRef.parse("nvidia/nemotron-embed")).orElseThrow();

        assertThat(embed.capabilities()).contains(Capability.EMBEDDING);
        assertThat(embed.id()).isEqualTo("nvidia/nemotron-3.5-embed-1b");
        assertThat(embed.dimensions()).isEqualTo(2048);
        assertThat(embed.requestDimensions()).isTrue();
        assertThat(embed.extraBody()).containsEntry("input_type", "passage");
        assertThat(registry.find("openrouter").orElseThrow().models()).allSatisfy(m ->
                assertThat(m.priceIn()).isNotNull());
    }

    @Test
    void theProdProfileDisablesTheMock() throws IOException {
        ProviderRegistry registry = registry(bind(true, Map.of()));

        assertThat(registry.find("mock")).hasValueSatisfying(p -> {
            assertThat(p.enabled()).isFalse();
            assertThat(p.disabledReason()).contains("allow-mock");
        });
    }

    @Test
    void aRouteToAnUnknownModelStopsStartup() throws IOException {
        LlmProperties valid = bind(false, Map.of());
        LlmProperties broken = new LlmProperties(valid.allowMock(), valid.defaultTimeout(), valid.providers(),
                Map.of("fast", List.of("mock/does-not-exist")), valid.budgets(), valid.cache(), valid.mock());

        assertThatThrownBy(() -> configuration.routingTable(broken, registry(broken)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("mock/does-not-exist");
    }

    @Test
    void anUnknownProtocolStopsStartup() throws IOException {
        LlmProperties valid = bind(false, Map.of());
        LlmProperties.Provider weird = new LlmProperties.Provider("carrier-pigeon", null, "http://x", null, false,
                null, Map.of(), Map.of(), List.of());

        assertThatThrownBy(() -> registry(new LlmProperties(true, valid.defaultTimeout(), Map.of("x", weird),
                Map.of(), valid.budgets(), valid.cache(), valid.mock())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("carrier-pigeon");
    }
}
