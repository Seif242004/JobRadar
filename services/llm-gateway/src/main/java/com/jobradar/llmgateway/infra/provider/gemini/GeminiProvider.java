package com.jobradar.llmgateway.infra.provider.gemini;

import com.jobradar.llmgateway.application.port.ChatProvider;
import com.jobradar.llmgateway.application.port.EmbeddingProvider;
import com.jobradar.llmgateway.application.port.ProviderCapabilities;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.Role;
import com.jobradar.llmgateway.domain.TokenEstimator;
import com.jobradar.llmgateway.domain.ToolCall;
import com.jobradar.llmgateway.domain.ToolDefinition;
import com.jobradar.llmgateway.domain.Usage;
import com.jobradar.llmgateway.infra.provider.Json;
import com.jobradar.llmgateway.infra.provider.JsonArguments;
import com.jobradar.llmgateway.infra.provider.ProviderHttp;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import com.jobradar.llmgateway.infra.provider.SseEvent;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Google's Generative Language API ({@code generateContent}, {@code streamGenerateContent?alt=sse},
 * {@code embedContent} / {@code batchEmbedContents}). Roles are {@code user} and {@code model}; tools are
 * {@code functionDeclarations}; tool results are {@code functionResponse} parts that name the function
 * rather than a call id, so the adapter looks the name up from the assistant turn that made the call.
 */
public class GeminiProvider implements ChatProvider, EmbeddingProvider {

    private static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(EnumSet.of(
            Capability.CHAT, Capability.TOOLS, Capability.JSON, Capability.VISION, Capability.STREAMING,
            Capability.EMBEDDING));

    private final ProviderSettings settings;
    private final ProviderHttp http;
    private final JsonMapper json;

    public GeminiProvider(ProviderSettings settings, JsonMapper json) {
        this.settings = settings;
        this.json = json;
        this.http = new ProviderHttp(settings.id(), settings.baseUrl(), json, settings.timeout());
    }

    @Override
    public String id() {
        return settings.id();
    }

    @Override
    public ProviderCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        JsonNode response = http.postJson(uri(request.model(), ":generateContent"), headers(), body(request));
        Parsed parsed = new Parsed();
        parsed.add(response, 0);
        if (response.path("candidates").isEmpty() && response.has("promptFeedback")) {
            return new ChatResponse(null, request.model(), ChatMessage.assistant(""), FinishReason.CONTENT_FILTER,
                    parsed.usage());
        }
        return new ChatResponse(Json.text(response.path("responseId")), Json.text(response.path("modelVersion")),
                ChatMessage.assistant(parsed.text.toString(), parsed.toolCalls), parsed.finishReason(), parsed.usage());
    }

    @Override
    public Stream<ChatChunk> stream(ChatRequest request) {
        Stream<String> lines = http.postForLines(uri(request.model(), ":streamGenerateContent?alt=sse"), headers(),
                body(request), "text/event-stream");
        Parsed state = new Parsed();
        // Each SSE event is a complete GenerateContentResponse holding the next piece of the answer.
        Stream<ChatChunk> chunks = SseEvent.events(lines).flatMap(event -> {
            int before = state.toolCalls.size();
            int textBefore = state.text.length();
            state.add(http.parse(event.data()), before);
            List<ChatChunk> out = new ArrayList<>();
            if (state.text.length() > textBefore) {
                out.add(new ChatChunk.Token(state.text.substring(textBefore)));
            }
            state.toolCalls.subList(before, state.toolCalls.size()).forEach(c -> out.add(new ChatChunk.ToolCallReady(c)));
            return out.stream();
        });
        return Stream.concat(chunks, Stream.of(state).flatMap(s -> Stream.of(
                new ChatChunk.Finished(s.finishReason(), s.usage()))));
    }

    @Override
    public EmbeddingResponse embed(EmbeddingRequest request) {
        String modelPath = "models/" + request.model();
        ArrayNode requests = Json.array();
        for (String input : request.inputs()) {
            ObjectNode item = Json.object().put("model", modelPath);
            item.set("content", Json.object().set("parts", Json.array().add(Json.object().put("text", input))));
            if (request.dimensions() != null) {
                item.put("outputDimensionality", request.dimensions());
            }
            Json.merge(item, settings.extraBody(request.model()), json);
            requests.add(item);
        }
        List<float[]> vectors = new ArrayList<>();
        if (requests.size() == 1) {
            JsonNode response = http.postJson(uri(request.model(), ":embedContent"), headers(), requests.get(0));
            vectors.add(Json.floats(response.path("embedding").path("values")));
        } else {
            ObjectNode body = Json.object();
            body.set("requests", requests);
            JsonNode response = http.postJson(uri(request.model(), ":batchEmbedContents"), headers(), body);
            for (JsonNode embedding : response.path("embeddings")) {
                vectors.add(Json.floats(embedding.path("values")));
            }
        }
        // The embedding endpoints report no token counts; estimate so the ledger is not empty.
        int tokens = request.inputs().stream().mapToInt(TokenEstimator::estimate).sum();
        return new EmbeddingResponse(request.model(), vectors, Usage.tokens(tokens, 0));
    }

    ObjectNode body(ChatRequest request) {
        ObjectNode body = Json.object();
        StringBuilder system = new StringBuilder();
        Map<String, String> toolNames = new HashMap<>();
        ArrayNode contents = Json.array();
        String currentRole = null;
        ArrayNode parts = null;
        for (ChatMessage m : request.messages()) {
            if (m.role() == Role.SYSTEM) {
                system.append(system.isEmpty() ? "" : "\n\n").append(m.content());
                continue;
            }
            String role = m.role() == Role.ASSISTANT ? "model" : "user";
            if (!role.equals(currentRole)) {
                parts = Json.array();
                contents.add(Json.object().put("role", role).set("parts", parts));
                currentRole = role;
            }
            switch (m.role()) {
                case ASSISTANT -> {
                    if (!m.content().isBlank()) {
                        parts.add(Json.object().put("text", m.content()));
                    }
                    for (ToolCall call : m.toolCalls()) {
                        toolNames.put(call.id(), call.name());
                        ObjectNode functionCall = Json.object().put("name", call.name());
                        functionCall.set("args", JsonArguments.object(json, call.arguments()));
                        parts.add(Json.object().set("functionCall", functionCall));
                    }
                }
                case TOOL -> {
                    ObjectNode response = Json.object();
                    JsonNode parsed = JsonArguments.parse(json, m.content());
                    response.set("content", parsed.isObject() || parsed.isArray() ? parsed
                            : Json.string(m.content()));
                    ObjectNode functionResponse = Json.object()
                            .put("name", toolNames.getOrDefault(m.toolCallId(), m.toolCallId()));
                    functionResponse.set("response", response);
                    parts.add(Json.object().set("functionResponse", functionResponse));
                }
                default -> parts.add(Json.object().put("text", m.content()));
            }
        }
        if (!system.isEmpty()) {
            body.set("systemInstruction", Json.object().set("parts", Json.array().add(Json.object().put("text", system.toString()))));
        }
        body.set("contents", contents);
        if (!request.tools().isEmpty()) {
            ArrayNode declarations = Json.array();
            for (ToolDefinition tool : request.tools()) {
                ObjectNode declaration = Json.object().put("name", tool.name()).put("description", tool.description());
                if (tool.parameters() != null && !tool.parameters().path("properties").isEmpty()) {
                    declaration.set("parameters", GeminiSchemas.sanitize(tool.parameters()));
                }
                declarations.add(declaration);
            }
            body.set("tools", Json.array().add(Json.object().set("functionDeclarations", declarations)));
            ObjectNode config = Json.object();
            switch (request.toolChoice().mode()) {
                case AUTO -> config.put("mode", "AUTO");
                case NONE -> config.put("mode", "NONE");
                case REQUIRED -> config.put("mode", "ANY");
                case TOOL -> {
                    config.put("mode", "ANY");
                    config.set("allowedFunctionNames", Json.array().add(request.toolChoice().name()));
                }
            }
            body.set("toolConfig", Json.object().set("functionCallingConfig", config));
        }
        ObjectNode generation = Json.object();
        if (request.temperature() != null) {
            generation.put("temperature", request.temperature());
        }
        if (request.maxTokens() != null) {
            generation.put("maxOutputTokens", request.maxTokens());
        }
        if (request.responseFormat() instanceof ResponseFormat.JsonSchema schema) {
            generation.put("responseMimeType", "application/json");
            generation.set("responseSchema", GeminiSchemas.sanitize(schema.schema()));
        }
        if (!generation.isEmpty()) {
            body.set("generationConfig", generation);
        }
        Json.merge(body, settings.extraBody(request.model()), json);
        return body;
    }

    private URI uri(String model, String action) {
        return URI.create(settings.url("/models/" + URLEncoder.encode(model, StandardCharsets.UTF_8) + action));
    }

    private Map<String, String> headers() {
        Map<String, String> headers = new LinkedHashMap<>(settings.headers());
        headers.put("x-goog-api-key", settings.apiKey());
        return headers;
    }

    /** Accumulates text, function calls, finish reason and usage across one or more response chunks. */
    private final class Parsed {
        final StringBuilder text = new StringBuilder();
        final List<ToolCall> toolCalls = new ArrayList<>();
        String finishReason = "";
        int inputTokens;
        int outputTokens;

        void add(JsonNode response, int callIndexBase) {
            JsonNode candidate = response.path("candidates").path(0);
            int index = callIndexBase;
            for (JsonNode part : candidate.path("content").path("parts")) {
                if (part.path("thought").asBoolean(false)) {
                    continue;
                }
                if (part.has("text")) {
                    text.append(Json.text(part.path("text")));
                } else if (part.has("functionCall")) {
                    JsonNode call = part.path("functionCall");
                    String id = Json.text(call.path("id"));
                    toolCalls.add(new ToolCall(id.isEmpty() ? "call_" + index : id, Json.text(call.path("name")),
                            call.path("args").isObject() ? call.path("args") : Json.object()));
                    index++;
                }
            }
            String reason = Json.text(candidate.path("finishReason"));
            if (!reason.isEmpty()) {
                finishReason = reason;
            }
            JsonNode usage = response.path("usageMetadata");
            if (usage.isObject()) {
                inputTokens = usage.path("promptTokenCount").asInt(inputTokens);
                outputTokens = usage.path("candidatesTokenCount").asInt(outputTokens)
                        + usage.path("thoughtsTokenCount").asInt(0);
            }
        }

        FinishReason finishReason() {
            if (!toolCalls.isEmpty()) {
                return FinishReason.TOOL_CALLS;
            }
            return switch (finishReason) {
                case "MAX_TOKENS" -> FinishReason.LENGTH;
                case "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> FinishReason.CONTENT_FILTER;
                default -> FinishReason.STOP;
            };
        }

        Usage usage() {
            return Usage.tokens(inputTokens, outputTokens);
        }
    }
}
