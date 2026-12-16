package com.jobradar.agent.testing;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Every JobRadar service the agent calls, faked by one JDK {@link HttpServer}: routes are
 * {@code "METHOD /path"} (exact path, query ignored) answered by a function of the request. Unknown
 * routes answer 404 with a problem document. Every request is recorded, with its Authorization header.
 */
public final class FakeServices implements AutoCloseable {

    /** A recorded request. */
    public record Request(String method, String path, String query, String body, String authorization,
            String proposedBy) {}

    /** A canned response. */
    public record Response(int status, String body) {
        public static Response json(String body) {
            return new Response(200, body);
        }
    }

    private final HttpServer server;
    private final Map<String, Function<Request, Response>> routes = new ConcurrentHashMap<>();
    public final List<Request> requests = new CopyOnWriteArrayList<>();

    public FakeServices() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public FakeServices on(String methodAndPath, Function<Request, Response> handler) {
        routes.put(methodAndPath, handler);
        return this;
    }

    public FakeServices json(String methodAndPath, String body) {
        return on(methodAndPath, r -> Response.json(body));
    }

    public List<Request> requestsTo(String pathPrefix) {
        return requests.stream().filter(r -> r.path().startsWith(pathPrefix)).toList();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                exchange.getRequestURI().getRawQuery(), body, exchange.getRequestHeaders().getFirst("Authorization"),
                exchange.getRequestHeaders().getFirst("X-JobRadar-Proposed-By"));
        requests.add(request);
        Function<Request, Response> handler = routes.get(request.method() + " " + request.path());
        Response response = handler == null
                ? new Response(404, "{\"type\":\"https://jobradar.dev/problems/not-found\",\"title\":\"Not found\","
                        + "\"status\":404,\"detail\":\"" + request.path() + " does not exist\"}")
                : handler.apply(request);
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type",
                response.status() >= 400 ? "application/problem+json" : "application/json");
        exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
