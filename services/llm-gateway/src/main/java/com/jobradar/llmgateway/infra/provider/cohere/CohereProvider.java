package com.jobradar.llmgateway.infra.provider.cohere;

import com.jobradar.llmgateway.application.port.ChatProvider;
import com.jobradar.llmgateway.application.port.EmbeddingProvider;
import com.jobradar.llmgateway.application.port.ProviderCapabilities;
import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.ToolCall;
import com.jobradar.llmgateway.domain.ToolDefinition;
import com.jobradar.llmgateway.domain.Usage;
import com.jobradar.llmgateway.infra.provider.Json;
import com.jobradar.llmgateway.infra.provider.JsonArguments;
import com.jobradar.llmgateway.infra.provider.ProviderHttp;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import com.jobradar.llmgateway.infra.provider.SseEvent;
import com.jobradar.llmgateway.infra.provider.ToolCallAccumulator;
import java.net.URI;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Cohere's Chat v2 and Embed v2 APIs. Close to OpenAI's message shape, but answers are content-part
 * arrays, finish reasons are upper case ({@code COMPLETE}, {@code TOOL_CALL}, {@code MAX_TOKENS}),
 * structured output is {@code response_format: {type: json_object, json_schema}}, and streams are typed
 * events ({@code content-delta}, {@code tool-call-start}, {@code tool-call-delta}, {@code message-end}).
 */
public class CohereProvider implements ChatProvider, EmbeddingProvider {

    private static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(EnumSet.of(
            Capability.CHAT, Capability.TOOLS, Capability.JSON, Capability.STREAMING, Capability.EMBEDDING));

    private final ProviderSettings settings;
    private final ProviderHttp http;
    private final JsonMapper json;

    public CohereProvider(ProviderSettings settings, JsonMapper json) {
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
        JsonNode response = http.postJson(URI.create(settings.url("/v2/chat")), headers(), body(request, false));
        JsonNode message = response.path("message");
        StringBuilder text = new StringBuilder();
        for (JsonNode part : message.path("content")) {
            if ("text".equals(Json.text(part.path("type")))) {
                text.append(Json.text(part.path("text")));
            }
        }
        List<ToolCall> toolCalls = new ArrayList<>();
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode function = call.path("function");
            toolCalls.add(new ToolCall(Json.text(call.path("id")), Json.text(function.path("name")),
                    JsonArguments.parse(json, Json.text(function.path("arguments")))));
        }
        return new ChatResponse(Json.text(response.path("id")), request.model(),
                ChatMessage.assistant(text.toString(), toolCalls),
                finishReason(Json.text(response.path("finish_reason")), !toolCalls.isEmpty()), usage(response.path("usage")));
    }

    @Override
    public Stream<ChatChunk> stream(ChatRequest request) {
        Stream<String> lines = http.postForLines(URI.create(settings.url("/v2/chat")), headers(), body(request, true),
                "text/event-stream");
        StreamState state = new StreamState();
        return Stream.concat(SseEvent.events(lines).flatMap(state::onEvent), Stream.of(state).flatMap(StreamState::finish));
    }

    @Override
    public EmbeddingResponse embed(EmbeddingRequest request) {
        ObjectNode body = Json.object();
        body.put("model", request.model());
        body.set("texts", Json.strings(request.inputs()));
        // v3+ models require an input type; configuration can override it per model.
        body.put("input_type", "search_document");
        body.set("embedding_types", Json.array().add("float"));
        if (request.dimensions() != null) {
            body.put("output_dimension", request.dimensions());
        }
        Json.merge(body, settings.extraBody(request.model()), json);
        JsonNode response = http.postJson(URI.create(settings.url("/v2/embed")), headers(), body);
        List<float[]> vectors = new ArrayList<>();
        for (JsonNode vector : response.path("embeddings").path("float")) {
            vectors.add(Json.floats(vector));
        }
        if (vectors.size() != request.inputs().size()) {
            throw ProviderException.protocol(id(), "returned " + vectors.size() + " embeddings for "
                    + request.inputs().size() + " texts");
        }
        int tokens = response.path("meta").path("billed_units").path("input_tokens").asInt(0);
        return new EmbeddingResponse(request.model(), vectors, Usage.tokens(tokens, 0));
    }

    ObjectNode body(ChatRequest request, boolean stream) {
        ObjectNode body = Json.object();
        body.put("model", request.model());
        ArrayNode messages = body.putArray("messages");
        for (ChatMessage m : request.messages()) {
            ObjectNode node = Json.object().put("role", m.role().wire());
            switch (m.role()) {
                case TOOL -> node.put("tool_call_id", m.toolCallId()).put("content", m.content());
                case ASSISTANT -> {
                    if (!m.content().isEmpty()) {
                        node.put("content", m.content());
                    }
                    if (m.hasToolCalls()) {
                        ArrayNode calls = node.putArray("tool_calls");
                        for (ToolCall call : m.toolCalls()) {
                            ObjectNode function = Json.object().put("name", call.name())
                                    .put("arguments", JsonArguments.text(json, call.arguments()));
                            calls.add(Json.object().put("id", call.id()).put("type", "function").set("function", function));
                        }
                    }
                }
                default -> node.put("content", m.content());
            }
            messages.add(node);
        }
        if (!request.tools().isEmpty()) {
            ArrayNode tools = body.putArray("tools");
            for (ToolDefinition tool : request.tools()) {
                ObjectNode function = Json.object().put("name", tool.name()).put("description", tool.description());
                function.set("parameters", tool.parameters() == null ? Json.object().put("type", "object") : tool.parameters());
                tools.add(Json.object().put("type", "function").set("function", function));
            }
            switch (request.toolChoice().mode()) {
                case REQUIRED, TOOL -> body.put("tool_choice", "REQUIRED");
                case NONE -> body.put("tool_choice", "NONE");
                case AUTO -> { }
            }
        }
        if (request.responseFormat() instanceof ResponseFormat.JsonSchema schema) {
            ObjectNode format = Json.object().put("type", "json_object");
            format.set("json_schema", schema.schema());
            body.set("response_format", format);
        }
        if (request.temperature() != null) {
            body.put("temperature", Math.min(1.0, request.temperature()));
        }
        if (request.maxTokens() != null) {
            body.put("max_tokens", request.maxTokens());
        }
        if (stream) {
            body.put("stream", true);
        }
        Json.merge(body, settings.extraBody(request.model()), json);
        return body;
    }

    private Map<String, String> headers() {
        Map<String, String> headers = new LinkedHashMap<>(settings.headers());
        headers.put("Authorization", "Bearer " + settings.apiKey());
        return headers;
    }

    static FinishReason finishReason(String reason, boolean hasToolCalls) {
        if (hasToolCalls) {
            return FinishReason.TOOL_CALLS;
        }
        return switch (reason) {
            case "MAX_TOKENS" -> FinishReason.LENGTH;
            case "TOOL_CALL" -> FinishReason.TOOL_CALLS;
            default -> FinishReason.STOP;
        };
    }

    private static Usage usage(JsonNode usage) {
        JsonNode tokens = usage.path("tokens").isObject() ? usage.path("tokens") : usage.path("billed_units");
        return Usage.tokens(tokens.path("input_tokens").asInt(0), tokens.path("output_tokens").asInt(0));
    }

    private final class StreamState {
        private final ToolCallAccumulator toolCalls = new ToolCallAccumulator(json);
        private String finishReason = "";
        private Usage usage;
        private boolean sawToolCalls;
        private boolean finished;

        Stream<ChatChunk> onEvent(SseEvent event) {
            if (finished) {
                return Stream.empty();
            }
            JsonNode data = http.parse(event.data());
            String type = Json.text(data.path("type")).isEmpty() ? String.valueOf(event.event()) : Json.text(data.path("type"));
            int index = data.path("index").asInt(0);
            JsonNode message = data.path("delta").path("message");
            switch (type) {
                case "content-delta" -> {
                    String text = Json.text(message.path("content").path("text"));
                    return text.isEmpty() ? Stream.empty() : Stream.of(new ChatChunk.Token(text));
                }
                case "tool-call-start" -> {
                    sawToolCalls = true;
                    JsonNode call = message.path("tool_calls");
                    toolCalls.start(index, Json.text(call.path("id")), Json.text(call.path("function").path("name")));
                    toolCalls.append(index, Json.text(call.path("function").path("arguments")));
                }
                case "tool-call-delta" -> toolCalls.append(index,
                        Json.text(message.path("tool_calls").path("function").path("arguments")));
                case "tool-call-end" -> {
                    return toolCalls.drain(index).stream().map(ChatChunk.ToolCallReady::new);
                }
                case "message-end" -> {
                    finishReason = Json.text(data.path("delta").path("finish_reason"));
                    usage = CohereProvider.usage(data.path("delta").path("usage"));
                    return finish();
                }
                default -> { }
            }
            return Stream.empty();
        }

        Stream<ChatChunk> finish() {
            if (finished) {
                return Stream.empty();
            }
            finished = true;
            List<ChatChunk> out = new ArrayList<>();
            toolCalls.drainAll().forEach(call -> out.add(new ChatChunk.ToolCallReady(call)));
            out.add(new ChatChunk.Finished(finishReason(finishReason, sawToolCalls), usage));
            return out.stream();
        }
    }
}
