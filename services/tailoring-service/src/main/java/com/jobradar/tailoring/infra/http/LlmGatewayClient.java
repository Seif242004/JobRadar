package com.jobradar.tailoring.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.DownstreamException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.client.RestClient;

/**
 * llm-gateway {@code POST /v1/chat} with a JSON-schema response format. The gateway owns providers,
 * fallbacks, caching and budgets; a 429 means the user's budget is spent and is reported as such, so
 * tailoring falls back to the deterministic selector instead of failing.
 */
public class LlmGatewayClient implements ChatGateway {

    static final String SERVICE = "llm-gateway";

    private final RestClient http;
    private final String profile;

    public LlmGatewayClient(RestClient http, String profile) {
        this.http = http;
        this.profile = profile;
    }

    @Override
    public Reply complete(Prompt prompt) {
        // Temperature 0: the same posting and profile should give the same selection.
        ChatRequest request = new ChatRequest(profile, prompt.userId(), prompt.purpose(),
                prompt.messages().stream().map(m -> new ChatMessage(m.role(), m.content())).toList(),
                new ResponseFormat("json_schema", prompt.schemaName(), prompt.schema()), 0.0, prompt.maxTokens());
        ChatResponse body = Downstream.call(SERVICE, () -> http.post()
                .uri("/v1/chat")
                .body(request)
                .retrieve()
                .body(ChatResponse.class));
        if (body == null || body.message() == null) {
            throw new DownstreamException(SERVICE, DownstreamException.ERROR, "chat response without a message");
        }
        Reply reply = new Reply(body.message().content(), body.model(), body.provider());
        if (reply.fromMock() && body.attempts() != null) {
            // The mock stands last in the route: when a real model was there and failed, say that, not "no model".
            for (ChatAttempt a : body.attempts()) {
                if ("budget".equals(a.reason())) {
                    throw new DownstreamException(SERVICE, DownstreamException.BUDGET_EXHAUSTED, "budget spent");
                }
                if (!"mock".equals(a.provider()) && (!"skipped".equals(a.outcome()) || "circuit_open".equals(a.reason()))) {
                    throw new DownstreamException(SERVICE, DownstreamException.UNAVAILABLE,
                            a.provider() + " " + a.outcome());
                }
            }
        }
        return reply;
    }

    record ChatRequest(String profile, UUID userId, String purpose, List<ChatMessage> messages,
            ResponseFormat responseFormat, double temperature, int maxTokens) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatMessage(String role, String content) {}

    record ResponseFormat(String type, String name, Map<String, Object> schema) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatResponse(String id, String provider, String model, ChatMessage message, String finishReason,
            List<ChatAttempt> attempts) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatAttempt(String provider, String outcome, String reason) {}
}
