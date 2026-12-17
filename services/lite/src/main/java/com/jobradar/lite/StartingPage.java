package com.jobradar.lite;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * Answers on the public port while the services start, which on a free host can take a minute or two
 * after it wakes up. The host sees the port open (so it doesn't give up on the deploy), and the site gets
 * a clear 503 with {@code Retry-After} it can show as "waking up" instead of a connection error.
 */
final class StartingPage implements AutoCloseable {

    private static final byte[] BODY = "{\"status\":\"starting\",\"detail\":\"JobRadar is waking up. Try again in a minute.\"}"
            .getBytes(StandardCharsets.UTF_8);

    private final HttpServer server;

    private StartingPage(HttpServer server) {
        this.server = server;
    }

    static StartingPage open(int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 16);
        server.createContext("/", exchange -> {
            var headers = exchange.getResponseHeaders();
            headers.set("Content-Type", "application/json");
            headers.set("Retry-After", "20");
            headers.set("Cache-Control", "no-store");
            // The site waits through answers that carry this header (frontend/src/lib/http/wake.ts).
            headers.set("X-JobRadar-Starting", "true");
            // The site is on another origin; without this the browser hides the 503 from it.
            String origin = exchange.getRequestHeaders().getFirst("Origin");
            if (origin != null) {
                headers.set("Access-Control-Allow-Origin", origin);
                headers.set("Vary", "Origin");
                headers.set("Access-Control-Allow-Headers", "*");
                headers.set("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,OPTIONS");
                headers.set("Access-Control-Expose-Headers", "X-JobRadar-Starting, Retry-After");
            }
            if ("OPTIONS".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(503, BODY.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(BODY);
            }
        });
        server.start();
        return new StartingPage(server);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
