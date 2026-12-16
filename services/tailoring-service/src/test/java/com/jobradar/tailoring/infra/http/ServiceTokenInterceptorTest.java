package com.jobradar.tailoring.infra.http;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.starter.client.ServiceTokenProvider;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ServiceTokenInterceptorTest {

    private static RestClient.Builder builder(Optional<ServiceTokenProvider> tokens) {
        return RestClient.builder().baseUrl("http://svc").requestInterceptor(new ServiceTokenInterceptor(tokens));
    }

    @Test
    void addsTheServiceTokenWhenTheRequestHasNone() {
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token()).thenReturn("service-token");
        RestClient.Builder builder = builder(Optional.of(tokens));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://svc/x")).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess());

        builder.build().get().uri("/x").retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void leavesAnExplicitAuthorizationAlone() {
        ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        RestClient.Builder builder = builder(Optional.of(tokens));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://svc/x")).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer other"))
                .andRespond(withSuccess());

        builder.build().get().uri("/x").header(HttpHeaders.AUTHORIZATION, "Bearer other").retrieve()
                .toBodilessEntity();

        server.verify();
    }

    @Test
    void withoutClientCredentialsNoHeaderIsAdded() {
        RestClient.Builder builder = builder(Optional.empty());
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://svc/x")).andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess());

        builder.build().get().uri("/x").retrieve().toBodilessEntity();

        server.verify();
    }
}
