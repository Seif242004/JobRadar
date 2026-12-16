package com.jobradar.agent.infra.llm;

import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.LlmClient;
import com.jobradar.agent.application.port.LlmException;
import com.jobradar.agent.application.port.LlmRequest;
import com.jobradar.agent.application.port.LlmResponse;
import com.jobradar.agent.application.port.RunCancelledException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * llm-gateway over HTTP. Every call carries a service token (scope {@code internal}) and never the
 * user's JWT: the gateway is internal-only, and a user's token must not reach a component that talks
 * to third-party model providers. The client is built without the starter's token-propagating
 * interceptor, so this holds whatever thread the call runs on.
 *
 * <p>Streaming reads the gateway's Server-Sent Events ({@code token}, {@code tool_call}, {@code done},
 * {@code error}) line by line, passes text on as it arrives, and takes the complete message from
 * {@code done}. Cancelling closes the response, which unblocks the read at once.
 */
public final class GatewayLlmClient implements LlmClient {

    private final RestClient http;
    private final GatewayWire wire;
    private final JsonMapper json;

    /**
     * @param builder      a builder already pointing at the gateway, with timeouts; its interceptors are
     *                     replaced
     * @param serviceToken supplies the client-credentials token for every request
     */
    public GatewayLlmClient(RestClient.Builder builder, Supplier<String> serviceToken, JsonMapper json) {
        this.http = builder.clone()
                .requestInterceptors(list -> list.clear())
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth(serviceToken.get());
                    return execution.execute(request, body);
                })
                .build();
        this.wire = new GatewayWire(json);
        this.json = json;
    }

    @Override
    public LlmResponse stream(LlmRequest request, TokenSink tokens, Cancellation cancellation) {
        cancellation.throwIfCancelled();
        try {
            return http.post()
                    .uri("/v1/chat/stream")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .body(wire.request(request))
                    .exchange((req, response) -> {
                        failOnError(response);
                        try (Cancellation.Registration ignored = cancellation.onCancel(() -> closeQuietly(response))) {
                            return readEvents(response.getBody(), tokens, cancellation);
                        }
                    });
        } catch (ResourceAccessException e) {
            if (cancellation.cancelled()) {
                throw new RunCancelledException();
            }
            throw new LlmException(503, "gateway-unreachable", "llm-gateway could not be reached", e);
        }
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        try {
            return http.post()
                    .uri("/v1/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(wire.request(request))
                    .exchange((req, response) -> {
                        failOnError(response);
                        return wire.response(json.readTree(response.getBody()));
                    });
        } catch (ResourceAccessException e) {
            throw new LlmException(503, "gateway-unreachable", "llm-gateway could not be reached", e);
        }
    }

    private LlmResponse readEvents(InputStream body, TokenSink tokens, Cancellation cancellation) {
        SseEventReader events = new SseEventReader(
                new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8)));
        try {
            for (SseEventReader.Event event = events.next(); event != null; event = events.next()) {
                cancellation.throwIfCancelled();
                switch (event.name()) {
                    case "token" -> {
                        String text = parse(event).path("text").asString("");
                        if (!text.isEmpty()) {
                            tokens.token(text);
                        }
                    }
                    case "done" -> {
                        return wire.response(parse(event));
                    }
                    case "error" -> {
                        JsonNode problem = parse(event);
                        throw new LlmException(problem.path("status").asInt(502), GatewayWire.slug(problem),
                                GatewayWire.detail(problem, "the model call failed"));
                    }
                    // tool_call events repeat what the done event carries in full; heartbeats carry nothing.
                    default -> { }
                }
            }
        } catch (UncheckedIOException e) {
            if (cancellation.cancelled()) {
                throw new RunCancelledException();
            }
            throw new LlmException(502, "stream-interrupted", "the model stream broke off", e);
        }
        cancellation.throwIfCancelled();
        throw new LlmException(502, "stream-ended", "the model stream ended without an answer");
    }

    private JsonNode parse(SseEventReader.Event event) {
        try {
            return json.readTree(event.data());
        } catch (JacksonException e) {
            throw new LlmException(502, "invalid-stream", "llm-gateway sent an event that is not JSON", e);
        }
    }

    private void failOnError(ClientHttpResponse response) throws IOException {
        if (!response.getStatusCode().isError()) {
            return;
        }
        int status = response.getStatusCode().value();
        JsonNode problem = null;
        try {
            problem = json.readTree(response.getBody());
        } catch (JacksonException | IOException e) {
            // Not a problem document; the status says enough.
        }
        throw new LlmException(status, GatewayWire.slug(problem),
                GatewayWire.detail(problem, "llm-gateway answered HTTP " + status));
    }

    /**
     * Closes the body stream itself, not just the response: Spring's response close drains the body to
     * reuse the connection, which would wait for a model that is still talking. Closing the stream
     * underneath aborts the read and drops the connection instead.
     */
    private static void closeQuietly(ClientHttpResponse response) {
        try {
            response.getBody().close();
        } catch (IOException | RuntimeException e) {
            // Already closed.
        }
    }
}
