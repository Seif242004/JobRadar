package com.jobradar.ingestion.infra.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class JdkHttpFetcherTests {

    @Test
    void aReadersOwnAcceptHeaderTakesThePlaceOfTheDefault() throws Exception {
        List<List<String>> accepted = new CopyOnWriteArrayList<>();
        HttpServer site = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        site.createContext("/", exchange -> {
            accepted.add(exchange.getRequestHeaders().get("Accept"));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        site.start();
        try {
            JdkHttpFetcher http = new JdkHttpFetcher(Duration.ofSeconds(5), Duration.ofSeconds(5), false);
            URI uri = URI.create("http://127.0.0.1:" + site.getAddress().getPort() + "/");
            http.get(uri, Map.of("Accept", "text/html"));
            http.get(uri, Map.of());
        } finally {
            site.stop(0);
        }

        assertThat(accepted.get(0)).containsExactly("text/html");
        assertThat(accepted.get(1)).singleElement().asString().startsWith("application/json");
    }
}
