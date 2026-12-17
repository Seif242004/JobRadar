package com.jobradar.matching.config;

import com.jobradar.matching.application.port.RankerGateway;
import com.jobradar.matching.infra.http.FallbackRanker;
import com.jobradar.matching.infra.http.IngestionServiceClient;
import com.jobradar.matching.infra.http.LlmGatewayClient;
import com.jobradar.matching.infra.http.ProfileServiceClient;
import com.jobradar.matching.infra.http.RankerServiceClient;
import com.jobradar.matching.infra.http.ServiceTokenInterceptor;
import com.jobradar.starter.JobRadarProperties;
import com.jobradar.starter.client.ServiceTokenProvider;
import java.net.URI;
import java.time.Clock;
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
 * per injection). Every downstream needs scope {@code internal}, so every call carries the service token,
 * never a forwarded user token: see {@link ServiceTokenInterceptor}.
 */
@Configuration(proxyBeanMethods = false)
public class HttpClientsConfig {

    @Bean
    ServiceTokenInterceptor serviceTokenInterceptor(JobRadarProperties jobradar,
            ObjectProvider<ServiceTokenProvider> provider) {
        return new ServiceTokenInterceptor(jobradar.internal().configured()
                ? Optional.ofNullable(provider.getIfAvailable()) : Optional.empty());
    }

    @Bean
    ProfileServiceClient profileServiceClient(RestClient.Builder builder, MatchingProperties properties,
            ServiceTokenInterceptor tokens) {
        var c = properties.clients();
        return new ProfileServiceClient(client(builder, tokens, c.profileService(), c.connectTimeout(), c.readTimeout()));
    }

    @Bean
    IngestionServiceClient ingestionServiceClient(RestClient.Builder builder, MatchingProperties properties,
            ServiceTokenInterceptor tokens) {
        var c = properties.clients();
        return new IngestionServiceClient(
                client(builder, tokens, c.ingestionService(), c.connectTimeout(), c.readTimeout()));
    }

    @Bean
    LlmGatewayClient llmGatewayClient(RestClient.Builder builder, MatchingProperties properties,
            ServiceTokenInterceptor tokens) {
        var c = properties.clients();
        return new LlmGatewayClient(client(builder, tokens, c.llmGateway(), c.connectTimeout(), c.llmReadTimeout()),
                properties.rerank().profile());
    }

    /** ranker-service, with its untrained heuristic in-process for when the service is not running. */
    @Bean
    RankerGateway rankerGateway(RestClient.Builder builder, MatchingProperties properties,
            ServiceTokenInterceptor tokens, Clock clock) {
        var c = properties.clients();
        return new FallbackRanker(
                new RankerServiceClient(client(builder, tokens, c.rankerService(), c.connectTimeout(), c.readTimeout())),
                clock);
    }

    static RestClient client(RestClient.Builder builder, ServiceTokenInterceptor tokens, URI baseUrl, Duration connect,
            Duration read) {
        return builder
                .baseUrl(baseUrl.toString())
                // First, so the starter's interceptor finds the header set and does not forward a user token.
                .requestInterceptors(list -> list.addFirst(tokens))
                // HTTP/1.1: the JDK client otherwise tries an h2c upgrade on cleartext POSTs, which the
                // ranker's ASGI server (uvicorn) rejects as an invalid request.
                .requestFactory(ClientHttpRequestFactoryBuilder.jdk()
                        .withHttpClientCustomizer(http -> http.version(java.net.http.HttpClient.Version.HTTP_1_1))
                        .build(HttpClientSettings.defaults().withTimeouts(connect, read)))
                .build();
    }
}
