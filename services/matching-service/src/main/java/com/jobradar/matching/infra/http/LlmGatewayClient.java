package com.jobradar.matching.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.matching.application.port.ChatGateway;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.EmbeddingGateway;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.client.RestClient;

/**
 * llm-gateway: {@code POST /v1/embeddings} and {@code POST /v1/chat}. The gateway owns providers,
 * fallbacks, caching and budgets; a 429 here means the budget is spent and is reported as such.
 */
public class LlmGatewayClient implements EmbeddingGateway, ChatGateway {

    static final String SERVICE = "llm-gateway";

    private final RestClient http;
    private final String chatProfile;

    public LlmGatewayClient(RestClient http, String chatProfile) {
        this.http = http;
        this.chatProfile = chatProfile;
    }

    @Override
    public Embeddings embed(List<String> inputs, UUID userId) {
        EmbeddingResponse body = Downstream.call(SERVICE, () -> http.post()
                .uri("/v1/embeddings")
                .body(new EmbeddingRequest("embedding", userId, "embed", inputs, DIMENSIONS))
                .retrieve()
                .body(EmbeddingResponse.class));
        if (body == null || body.vectors() == null || body.vectors().size() != inputs.size()) {
            throw new DownstreamException(SERVICE, DownstreamException.ERROR, "expected " + inputs.size() + " vectors");
        }
        // Every vector column is vector(1024); a wrong size would only fail later, inside an insert.
        for (float[] vector : body.vectors()) {
            if (vector == null || vector.length != DIMENSIONS) {
                throw new DownstreamException(SERVICE, DownstreamException.ERROR, "expected " + DIMENSIONS + " dimensions");
            }
        }
        return new Embeddings(body.model(), body.vectors(), "mock".equals(body.provider()));
    }

    @Override
    public Reply complete(Prompt prompt) {
        ChatRequest request = new ChatRequest(chatProfile, prompt.userId(), prompt.purpose(),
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
        return new Reply(body.message().content(), body.model(), body.provider());
    }

    record EmbeddingRequest(String profile, UUID userId, String purpose, List<String> inputs, int dimensions) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EmbeddingResponse(String provider, String model, Integer dimensions, List<float[]> vectors) {}

    record ChatRequest(String profile, UUID userId, String purpose, List<ChatMessage> messages,
            ResponseFormat responseFormat, double temperature, int maxTokens) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatMessage(String role, String content) {}

    record ResponseFormat(String type, String name, Map<String, Object> schema) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatResponse(String id, String provider, String model, ChatMessage message, String finishReason) {}
}
