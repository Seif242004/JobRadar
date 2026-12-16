package com.jobradar.tailoring.config;

import com.jobradar.starter.JobRadarProperties;
import com.jobradar.starter.client.ServiceTokenProvider;
import com.jobradar.tailoring.infra.http.IngestionServiceClient;
import com.jobradar.tailoring.infra.http.LlmGatewayClient;
import com.jobradar.tailoring.infra.http.ProfileServiceClient;
import com.jobradar.tailoring.infra.http.ServiceTokenInterceptor;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * One {@link RestClient} per downstream, each from Spring's auto-configured builder (a fresh prototype
 * per injection). Every call carries the service token: see {@link ServiceTokenInterceptor} for why.
 */
@Configuration(proxyBeanMethods = false)
public class HttpClientsConfig {

    @Bean
    ServiceTokenInterceptor serviceTokenInterceptor(JobRadarProperties properties,
            ObjectProvider<ServiceTokenProvider> provider) {
        return new ServiceTokenInterceptor(properties.internal().configured()
                ? Optional.ofNullable(provider.getIfAvailable()) : Optional.empty());
    }

    @Bean
    ProfileServiceClient profileServiceClient(RestClient.Builder builder, ServiceTokenInterceptor tokens,
            TailoringProperties properties) {
        var c = properties.clients();
        return new ProfileServiceClient(client(builder, tokens, c.profileService(), c.connectTimeout(), c.readTimeout()));
    }

    @Bean
    IngestionServiceClient ingestionServiceClient(RestClient.Builder builder, ServiceTokenInterceptor tokens,
            TailoringProperties properties) {
        var c = properties.clients();
        return new IngestionServiceClient(
                client(builder, tokens, c.ingestionService(), c.connectTimeout(), c.readTimeout()));
    }

    @Bean
    LlmGatewayClient llmGatewayClient(RestClient.Builder builder, ServiceTokenInterceptor tokens,
            TailoringProperties properties) {
        var c = properties.clients();
        return new LlmGatewayClient(client(builder, tokens, c.llmGateway(), c.connectTimeout(), c.llmReadTimeout()),
                properties.llm().profile());
    }

    private static RestClient client(RestClient.Builder builder, ServiceTokenInterceptor tokens, URI baseUrl,
            Duration connect, Duration read) {
        return builder
                .baseUrl(baseUrl.toString())
                // First, so the starter's interceptor finds the header set and does not forward a user token.
                .requestInterceptors(list -> list.addFirst(tokens))
                .requestFactory(ClientHttpRequestFactoryBuilder.jdk()
                        .build(HttpClientSettings.defaults().withTimeouts(connect, read)))
                .build();
    }
}
