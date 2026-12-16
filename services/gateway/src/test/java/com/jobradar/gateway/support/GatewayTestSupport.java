package com.jobradar.gateway.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Runs the real gateway on a random port in front of {@link StubBackends}. Redis points at a closed
 * port, so every test here also proves that the gateway fails open when Redis is down.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.data.redis.url=redis://localhost:1",
    "jobradar.gateway.allowed-origins=http://localhost:5173",
    "management.tracing.export.enabled=false"
})
@AutoConfigureWebTestClient
public abstract class GatewayTestSupport {

    @Autowired
    protected WebTestClient client;

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        StubBackends.register(registry);
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }

    protected WebTestClient.ResponseSpec getAs(String token, String path) {
        return client.get().uri(path).header(HttpHeaders.AUTHORIZATION, bearer(token)).exchange();
    }

    protected Echo echoOf(WebTestClient.ResponseSpec response) {
        return response.expectStatus().isOk().expectBody(Echo.class).returnResult().getResponseBody();
    }
}
