package com.jobradar.gateway.support;

import com.jobradar.gateway.routing.Backend;
import io.netty.handler.codec.http.HttpHeaderNames;
import java.time.Duration;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.test.context.DynamicPropertyRegistry;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerRequest;
import reactor.netty.http.server.HttpServerResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * One tiny Netty HTTP server per backend, started once per test JVM. Every server answers with a JSON
 * echo of what reached it ({@code service}, {@code method}, {@code path}, {@code query},
 * {@code headers}), so tests can see the rewritten path and the forwarded headers. The identity stub
 * also serves the JWKS, and the notification stub serves a slow SSE stream on
 * {@code /notifications/stream}: one event at once, the next after {@link #SECOND_EVENT_DELAY}.
 */
public final class StubBackends {

    public static final Duration SECOND_EVENT_DELAY = Duration.ofSeconds(3);

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<Backend, DisposableServer> SERVERS = start();

    private StubBackends() {}

    /** Points the gateway at the stubs, at the stub JWKS, and at a Redis that is not there. */
    public static void register(DynamicPropertyRegistry registry) {
        register(registry, Set.of());
    }

    /** Like {@link #register(DynamicPropertyRegistry)}, with the given backends pointed at a closed port. */
    public static void register(DynamicPropertyRegistry registry, Set<Backend> down) {
        SERVERS.forEach((backend, server) -> registry.add("jobradar.gateway.services." + propertyName(backend),
                () -> "http://localhost:" + (down.contains(backend) ? 1 : server.port())));
        registry.add("jobradar.gateway.jwks-uri",
                () -> "http://localhost:" + SERVERS.get(Backend.IDENTITY).port() + "/.well-known/jwks.json");
        registry.add("jobradar.gateway.issuer", () -> TestTokens.ISSUER);
    }

    private static String propertyName(Backend backend) {
        return switch (backend) {
            case LLM_GATEWAY -> "llm-gateway";
            default -> backend.name().toLowerCase(Locale.ROOT);
        };
    }

    private static Map<Backend, DisposableServer> start() {
        Map<Backend, DisposableServer> servers = new EnumMap<>(Backend.class);
        for (Backend backend : Backend.values()) {
            servers.put(backend, HttpServer.create()
                    .host("localhost")
                    .port(0)
                    .handle((request, response) -> handle(backend, request, response))
                    .bindNow());
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> servers.values().forEach(DisposableServer::disposeNow)));
        return Map.copyOf(servers);
    }

    private static org.reactivestreams.Publisher<Void> handle(Backend backend, HttpServerRequest request,
            HttpServerResponse response) {
        String path = request.fullPath();
        if (backend == Backend.IDENTITY && path.equals("/.well-known/jwks.json")) {
            return response.header(HttpHeaderNames.CONTENT_TYPE, "application/json").sendString(Mono.just(TestTokens.jwks()));
        }
        if (backend == Backend.NOTIFICATION && path.equals("/notifications/stream")) {
            Flux<String> events = Flux.concat(
                    Mono.just("event: notification\ndata: first\n\n"),
                    Mono.just("event: notification\ndata: second\n\n").delayElement(SECOND_EVENT_DELAY));
            return response.header(HttpHeaderNames.CONTENT_TYPE, "text/event-stream").sendString(events);
        }
        return request.receive().aggregate().asString().defaultIfEmpty("").flatMap(body -> {
            Map<String, String> headers = new TreeMap<>();
            request.requestHeaders().forEach(entry ->
                    headers.merge(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue(), (a, b) -> a + "," + b));
            Map<String, Object> echo = new LinkedHashMap<>();
            echo.put("service", backend.name());
            echo.put("method", request.method().name());
            echo.put("path", path);
            String uri = request.uri();
            echo.put("query", uri.contains("?") ? uri.substring(uri.indexOf('?') + 1) : "");
            echo.put("headers", headers);
            echo.put("body", body);
            return response.header(HttpHeaderNames.CONTENT_TYPE, "application/json")
                    .sendString(Mono.just(JSON.writeValueAsString(echo)))
                    .then();
        });
    }
}
