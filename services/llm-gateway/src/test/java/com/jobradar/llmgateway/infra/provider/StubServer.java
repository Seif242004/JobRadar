package com.jobradar.llmgateway.infra.provider;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A tiny local HTTP server for adapter tests (WireMock is not available offline). Responses are queued and
 * served in order; every request is recorded so tests can assert on the translated wire request.
 */
public final class StubServer implements AutoCloseable {

    public record Recorded(String method, String path, String query, Map<String, String> headers, String body) {

        public JsonNode json() {
            return JSON.readTree(body);
        }

        public String header(String name) {
            return headers.get(name.toLowerCase(java.util.Locale.ROOT));
        }
    }

    private record Response(int status, String contentType, String body, long delayMs) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final Deque<Response> responses = new ArrayDeque<>();
    private final List<Recorded> requests = new ArrayList<>();

    public StubServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public StubServer json(int status, String body) {
        return enqueue(new Response(status, "application/json", body, 0));
    }

    public StubServer sse(String body) {
        return enqueue(new Response(200, "text/event-stream", body, 0));
    }

    public StubServer ndjson(String body) {
        return enqueue(new Response(200, "application/x-ndjson", body, 0));
    }

    public StubServer delayed(long delayMs, String body) {
        return enqueue(new Response(200, "application/json", body, delayMs));
    }

    /** Queues a fixture from {@code src/test/resources/fixtures/}. */
    public StubServer fixture(String path) {
        String contentType = path.endsWith(".sse") ? "text/event-stream"
                : path.endsWith(".ndjson") ? "application/x-ndjson" : "application/json";
        return enqueue(new Response(200, contentType, read(path), 0));
    }

    public static String read(String path) {
        try (InputStream in = StubServer.class.getResourceAsStream("/fixtures/" + path)) {
            if (in == null) {
                throw new IllegalArgumentException("no fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized List<Recorded> requests() {
        return List.copyOf(requests);
    }

    public Recorded lastRequest() {
        List<Recorded> all = requests();
        return all.get(all.size() - 1);
    }

    private synchronized StubServer enqueue(Response response) {
        responses.add(response);
        return this;
    }

    private void handle(HttpExchange exchange) throws IOException {
        Map<String, String> headers = new TreeMap<>();
        exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(java.util.Locale.ROOT), String.join(",", v)));
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Response response;
        synchronized (this) {
            requests.add(new Recorded(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestURI().getRawQuery(), headers, body));
            response = responses.isEmpty() ? new Response(500, "application/json",
                    "{\"error\":{\"message\":\"no stubbed response\"}}", 0) : responses.poll();
        }
        if (response.delayMs() > 0) {
            try {
                Thread.sleep(response.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", response.contentType());
        exchange.sendResponseHeaders(response.status(), bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
