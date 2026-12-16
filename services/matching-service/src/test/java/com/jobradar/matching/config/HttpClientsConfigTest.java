package com.jobradar.matching.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.matching.infra.http.ServiceTokenInterceptor;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

class HttpClientsConfigTest {

    /** uvicorn (the ranker) answers "Invalid HTTP request" to the JDK client's default h2c upgrade. */
    @Test
    void postsWithPlainHttp11AndNoUpgradeHeader() throws Exception {
        AtomicReference<String> upgrade = new AtomicReference<>("unset");
        AtomicReference<String> protocol = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/score", exchange -> {
            upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            protocol.set(exchange.getProtocol());
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            RestClient client = HttpClientsConfig.client(RestClient.builder(),
                    new ServiceTokenInterceptor(Optional.empty()),
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2),
                    Duration.ofSeconds(5));

            client.post().uri("/score").contentType(MediaType.APPLICATION_JSON).body("{\"rows\":[]}")
                    .retrieve().toBodilessEntity();

            assertThat(upgrade.get()).isNull();
            assertThat(protocol.get()).isEqualTo("HTTP/1.1");
        } finally {
            server.stop(0);
        }
    }
}
