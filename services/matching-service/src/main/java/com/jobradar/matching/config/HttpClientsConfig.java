package com.jobradar.matching.config;

import com.jobradar.matching.infra.http.IngestionServiceClient;
import com.jobradar.matching.infra.http.LlmGatewayClient;
import com.jobradar.matching.infra.http.ProfileServiceClient;
import com.jobradar.matching.infra.http.RankerServiceClient;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * One {@link RestClient} per downstream, each from Spring's auto-configured builder (a fresh prototype
 * per injection), so the starter's interceptor adds the user's token or a service token to every call.
 */
@Configuration(proxyBeanMethods = false)
public class HttpClientsConfig {

    @Bean
    ProfileServiceClient profileServiceClient(RestClient.Builder builder, MatchingProperties properties) {
        var c = properties.clients();
        return new ProfileServiceClient(client(builder, c.profileService(), c.connectTimeout(), c.readTimeout()));
    }

    @Bean
    IngestionServiceClient ingestionServiceClient(RestClient.Builder builder, MatchingProperties properties) {
        var c = properties.clients();
        return new IngestionServiceClient(client(builder, c.ingestionService(), c.connectTimeout(), c.readTimeout()));
    }

    @Bean
    LlmGatewayClient llmGatewayClient(RestClient.Builder builder, MatchingProperties properties) {
        var c = properties.clients();
        return new LlmGatewayClient(client(builder, c.llmGateway(), c.connectTimeout(), c.llmReadTimeout()),
                properties.rerank().profile());
    }

    @Bean
    RankerServiceClient rankerServiceClient(RestClient.Builder builder, MatchingProperties properties) {
        var c = properties.clients();
        return new RankerServiceClient(client(builder, c.rankerService(), c.connectTimeout(), c.readTimeout()));
    }

    private static RestClient client(RestClient.Builder builder, URI baseUrl, Duration connect, Duration read) {
        return builder
                .baseUrl(baseUrl.toString())
                .requestFactory(ClientHttpRequestFactoryBuilder.jdk()
                        .build(HttpClientSettings.defaults().withTimeouts(connect, read)))
                .build();
    }
}
