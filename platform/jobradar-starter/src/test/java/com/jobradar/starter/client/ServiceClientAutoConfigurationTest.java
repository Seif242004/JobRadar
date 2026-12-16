package com.jobradar.starter.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Guards the startup path that used to crash: with client credentials configured, the token provider
 * and the shared {@code RestClient.Builder} must not depend on each other while being created.
 */
class ServiceClientAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class,
                    ServiceClientAutoConfiguration.class));

    @Test
    void startsWithClientCredentialsConfigured() {
        runner.withPropertyValues(
                        "jobradar.internal.token-uri=http://identity/oauth2/token",
                        "jobradar.internal.client-id=profile-service",
                        "jobradar.internal.client-secret=test-only")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ServiceTokenProvider.class);
                    assertThat(context.getBean(RestClient.Builder.class).build()).isNotNull();
                });
    }

    @Test
    void startsWithoutClientCredentials() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(RestClient.Builder.class).build()).isNotNull();
        });
    }

    @Test
    void sharedClientsSendTheServiceTokenWhenNoUserIsPresent() {
        RestClient.Builder tokenBuilder = RestClient.builder();
        MockRestServiceServer identity = MockRestServiceServer.bindTo(tokenBuilder).build();
        identity.expect(requestTo("http://identity/oauth2/token"))
                .andRespond(withSuccess("{\"access_token\":\"svc-token\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
        var internal = new com.jobradar.starter.JobRadarProperties.Internal(
                java.net.URI.create("http://identity/oauth2/token"), "profile-service", "test-only");
        ServiceTokenProvider provider = new ServiceTokenProvider(internal, tokenBuilder, java.time.Clock.systemUTC());

        RestClient.Builder callerBuilder = RestClient.builder()
                .requestInterceptor(new BearerTokenInterceptor(() -> java.util.Optional.of(provider)));
        MockRestServiceServer callee = MockRestServiceServer.bindTo(callerBuilder).build();
        callee.expect(requestTo("http://matching/internal/ping"))
                .andExpect(header("Authorization", "Bearer svc-token"))
                .andRespond(withSuccess());

        callerBuilder.build().get().uri("http://matching/internal/ping").retrieve().toBodilessEntity();

        identity.verify();
        callee.verify();
    }
}
