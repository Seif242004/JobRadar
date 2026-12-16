package com.jobradar.application.config;

import com.jobradar.application.infra.http.IngestionServiceClient;
import com.jobradar.application.infra.http.ProfileServiceClient;
import com.jobradar.application.infra.http.ServiceTokenInterceptor;
import com.jobradar.application.infra.http.TailoringServiceClient;
import com.jobradar.starter.JobRadarProperties;
import com.jobradar.starter.client.ServiceTokenProvider;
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
 * One {@link RestClient} per downstream, from Spring's builder (a fresh prototype per injection), with
 * the timeouts from docs/v2/06 and the service token: these are all {@code /internal/**} calls.
 */
@Configuration(proxyBeanMethods = false)
public class HttpClientsConfiguration {

    @Bean
    ServiceTokenInterceptor serviceTokenInterceptor(JobRadarProperties jobradar,
            ObjectProvider<ServiceTokenProvider> tokens) {
        return new ServiceTokenInterceptor(jobradar.internal().configured()
                ? Optional.ofNullable(tokens.getIfAvailable()) : Optional.empty());
    }

    @Bean
    ProfileServiceClient profileServiceClient(RestClient.Builder builder, ClientsProperties clients,
            ServiceTokenInterceptor tokens) {
        return new ProfileServiceClient(client(builder, tokens, clients.profileService(), clients.connectTimeout(),
                clients.readTimeout()));
    }

    @Bean
    IngestionServiceClient ingestionServiceClient(RestClient.Builder builder, ClientsProperties clients,
            ServiceTokenInterceptor tokens) {
        return new IngestionServiceClient(client(builder, tokens, clients.ingestionService(), clients.connectTimeout(),
                clients.readTimeout()));
    }

    @Bean
    TailoringServiceClient tailoringServiceClient(RestClient.Builder builder, ClientsProperties clients,
            ServiceTokenInterceptor tokens) {
        return new TailoringServiceClient(client(builder, tokens, clients.tailoringService(),
                clients.connectTimeout(), clients.pdfReadTimeout()));
    }

    private static RestClient client(RestClient.Builder builder, ServiceTokenInterceptor tokens, URI baseUrl,
            Duration connect, Duration read) {
        return builder
                .baseUrl(baseUrl.toString())
                // Added after the starter's interceptor, so the service token replaces a forwarded user token.
                .requestInterceptor(tokens)
                .requestFactory(ClientHttpRequestFactoryBuilder.jdk()
                        .build(HttpClientSettings.defaults().withTimeouts(connect, read)))
                .build();
    }
}
