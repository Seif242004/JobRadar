package com.jobradar.agent.infra.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.LlmException;
import com.jobradar.agent.application.port.LlmRequest;
import com.jobradar.agent.application.port.LlmResponse;
import com.jobradar.agent.application.port.RunCancelledException;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.domain.chat.ChatMessage;
import com.jobradar.agent.domain.chat.ToolCall;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GatewayLlmClientTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DONE = """
            {"id": "r1", "provider": "groq", "model": "llama-3.3-70b", "finishReason": "TOOL_CALLS",
             "message": {"role": "assistant", "content": "Let me look.",
                         "toolCalls": [{"id": "c1", "name": "search_postings", "arguments": {"query": "java"}},
                                       {"name": "list_matches", "arguments": "{\\"limit\\": 5}"}]},
             "usage": {"inputTokens": 812, "outputTokens": 40, "costUsd": 0.00051}, "attempts": 1, "cached": false}""";

    private HttpServer server;
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final List<JsonNode> bodies = new CopyOnWriteArrayList<>();
    private volatile Responder responder;

    @FunctionalInterface
    interface Responder {
        void respond(HttpExchange exchange) throws IOException;
    }

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            bodies.add(JSON.readTree(exchange.getRequestBody().readAllBytes()));
            responder.respond(exchange);
        });
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private GatewayLlmClient client() {
        // The builder's own interceptor stands for the starter's user-token propagation: it must be dropped.
        RestClient.Builder builder = RestClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth("user-jwt");
                    return execution.execute(request, body);
                });
        return new GatewayLlmClient(builder, () -> "service-token", JSON);
    }

    private static LlmRequest request() {
        return new LlmRequest("smart", UUID.fromString("0193e0a0-0000-7000-8000-000000000001"), "agent",
                List.of(ChatMessage.system("sys"), ChatMessage.user("hi"),
                        ChatMessage.assistant("", List.of(new ToolCall("c0", "get_profile", JSON.createObjectNode()))),
                        ChatMessage.tool("c0", "<tool_result>…</tool_result>")),
                List.of(new LlmRequest.ToolSpec("get_profile", "Reads the profile", Schemas.parse("{\"type\":\"object\"}"))),
                null, 0.2, 1024);
    }

    private static void sse(HttpExchange exchange, String... events) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        try (OutputStream out = exchange.getResponseBody()) {
            for (String event : events) {
                out.write(event.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        }
    }

    private static void problem(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Test
    void streamsTokensAndReturnsTheDoneMessage() {
        responder = ex -> sse(ex,
                "event: token\ndata: {\"text\":\"Let \"}\n\n",
                ": heartbeat\n\n",
                "event: token\ndata: {\"text\":\"me look.\"}\n\n",
                "event: tool_call\ndata: {\"id\":\"c1\",\"name\":\"search_postings\"}\n\n",
                "event: done\ndata: " + DONE.replace("\n", "") + "\n\n");
        List<String> tokens = new CopyOnWriteArrayList<>();

        LlmResponse response = client().stream(request(), tokens::add, new Cancellation());

        assertThat(tokens).containsExactly("Let ", "me look.");
        assertThat(response.provider()).isEqualTo("groq");
        assertThat(response.finishReason()).isEqualTo("tool_calls");
        assertThat(response.usage().inputTokens()).isEqualTo(812);
        assertThat(response.usage().costUsd()).isEqualByComparingTo(new BigDecimal("0.00051"));
        assertThat(response.message().toolCalls()).extracting(ToolCall::id).containsExactly("c1", "call_2");
        assertThat(response.message().toolCalls().get(1).arguments().path("limit").asInt()).isEqualTo(5);
    }

    @Test
    void sendsTheServiceTokenNeverTheUserTokenAndTheGatewayShape() {
        responder = ex -> sse(ex, "event: done\ndata: " + DONE.replace("\n", "") + "\n\n");

        client().stream(request(), t -> { }, new Cancellation());

        assertThat(authorizations).containsExactly("Bearer service-token");
        JsonNode body = bodies.getFirst();
        assertThat(body.path("profile").asString()).isEqualTo("smart");
        assertThat(body.path("purpose").asString()).isEqualTo("agent");
        assertThat(body.path("userId").asString()).isEqualTo("0193e0a0-0000-7000-8000-000000000001");
        assertThat(body.path("messages").get(2).path("toolCalls").get(0).path("name").asString())
                .isEqualTo("get_profile");
        assertThat(body.path("messages").get(3).path("role").asString()).isEqualTo("tool");
        assertThat(body.path("messages").get(3).path("toolCallId").asString()).isEqualTo("c0");
        assertThat(body.path("tools").get(0).path("parameters").path("type").asString()).isEqualTo("object");
        assertThat(body.has("responseFormat")).isFalse();
    }

    @Test
    void anErrorEventBecomesAnLlmException() {
        responder = ex -> sse(ex, "event: token\ndata: {\"text\":\"x\"}\n\n",
                "event: error\ndata: {\"type\":\"https://jobradar.dev/problems/no-provider-available\","
                        + "\"title\":\"No provider\",\"status\":503,\"detail\":\"every provider failed\"}\n\n");

        assertThatThrownBy(() -> client().stream(request(), t -> { }, new Cancellation()))
                .isInstanceOfSatisfying(LlmException.class, e -> {
                    assertThat(e.status()).isEqualTo(503);
                    assertThat(e.problemType()).isEqualTo("no-provider-available");
                    assertThat(e.getMessage()).isEqualTo("every provider failed");
                });
    }

    @Test
    void anHttpProblemBecomesAnLlmException() {
        responder = ex -> problem(ex, 429, "{\"type\":\"https://jobradar.dev/problems/budget-exhausted\","
                + "\"title\":\"Budget exhausted\",\"status\":429,\"detail\":\"monthly LLM budget spent\"}");

        assertThatThrownBy(() -> client().stream(request(), t -> { }, new Cancellation()))
                .isInstanceOfSatisfying(LlmException.class, e -> {
                    assertThat(e.status()).isEqualTo(429);
                    assertThat(e.problemType()).isEqualTo("budget-exhausted");
                });
    }

    @Test
    void aStreamThatEndsWithoutDoneIsAnError() {
        responder = ex -> sse(ex, "event: token\ndata: {\"text\":\"x\"}\n\n");

        assertThatThrownBy(() -> client().stream(request(), t -> { }, new Cancellation()))
                .isInstanceOfSatisfying(LlmException.class, e -> assertThat(e.problemType()).isEqualTo("stream-ended"));
    }

    @Test
    void cancellingClosesTheStreamAtOnce() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        responder = ex -> {
            ex.getResponseHeaders().set("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            OutputStream out = ex.getResponseBody();
            out.write("event: token\ndata: {\"text\":\"first\"}\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                release.await(10, TimeUnit.SECONDS); // a model that never finishes
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        };
        Cancellation cancellation = new Cancellation();
        long started = System.nanoTime();

        try {
            // The client goes away while the read is blocked waiting for the next token.
            assertThatThrownBy(() -> client().stream(request(), t -> Thread.ofVirtual().start(() -> {
                sleep(200);
                cancellation.cancel();
            }), cancellation)).isInstanceOf(RunCancelledException.class);
            assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)).isLessThan(5);
        } finally {
            release.countDown();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void completeUsesThePlainEndpoint() {
        responder = ex -> {
            byte[] bytes = DONE.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(bytes);
            }
        };

        LlmResponse response = client().complete(request());

        assertThat(response.message().content()).isEqualTo("Let me look.");
        assertThat(authorizations).containsExactly("Bearer service-token");
    }

    @Test
    void anUnreachableGatewayIsAServiceUnavailable() {
        int port = server.getAddress().getPort();
        server.stop(0);
        GatewayLlmClient client = new GatewayLlmClient(RestClient.builder().baseUrl("http://127.0.0.1:" + port),
                () -> "t", JSON);

        assertThatThrownBy(() -> client.stream(request(), t -> { }, new Cancellation()))
                .isInstanceOfSatisfying(LlmException.class, e -> {
                    assertThat(e.status()).isEqualTo(503);
                    assertThat(e.problemType()).isEqualTo("gateway-unreachable");
                });
    }
}
