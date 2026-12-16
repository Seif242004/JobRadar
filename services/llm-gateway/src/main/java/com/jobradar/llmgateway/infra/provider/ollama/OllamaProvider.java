package com.jobradar.llmgateway.infra.provider.ollama;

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
import java.net.URI;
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
 * Ollama's native API ({@code /api/chat}, {@code /api/embed}): any local model with no key and no cost.
 * Streams are newline-delimited JSON rather than SSE; tool calls carry arguments as objects and have no
 * ids, so the adapter assigns deterministic ones; structured output is the {@code format} field holding the
 * schema itself.
 */
public class OllamaProvider implements ChatProvider, EmbeddingProvider {

    private static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(EnumSet.of(
            Capability.CHAT, Capability.TOOLS, Capability.JSON, Capability.VISION, Capability.STREAMING,
            Capability.EMBEDDING));

    private final ProviderSettings settings;
    private final ProviderHttp http;
    private final JsonMapper json;

    public OllamaProvider(ProviderSettings settings, JsonMapper json) {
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
        JsonNode response = http.postJson(URI.create(settings.url("/api/chat")), headers(), body(request, false));
        if (response.has("error")) {
            throw ProviderException.protocol(id(), Json.text(response.path("error")));
        }
        List<ToolCall> toolCalls = toolCalls(response.path("message").path("tool_calls"), 0);
        return new ChatResponse(null, Json.text(response.path("model")),
                ChatMessage.assistant(Json.text(response.path("message").path("content")), toolCalls),
                finishReason(Json.text(response.path("done_reason")), !toolCalls.isEmpty()), usage(response));
    }

    @Override
    public Stream<ChatChunk> stream(ChatRequest request) {
        Stream<String> lines = http.postForLines(URI.create(settings.url("/api/chat")), headers(), body(request, true),
                "application/x-ndjson");
        int[] callCount = {0};
        boolean[] sawToolCalls = {false};
        return lines.filter(line -> !line.isBlank()).flatMap(line -> {
            JsonNode chunk = http.parse(line);
            if (chunk.has("error")) {
                throw new ProviderException(id(), ProviderException.Kind.SERVER_ERROR, 0,
                        id() + " failed mid-stream: " + Json.text(chunk.path("error")));
            }
            List<ChatChunk> out = new ArrayList<>();
            String text = Json.text(chunk.path("message").path("content"));
            if (!text.isEmpty()) {
                out.add(new ChatChunk.Token(text));
            }
            List<ToolCall> calls = toolCalls(chunk.path("message").path("tool_calls"), callCount[0]);
            callCount[0] += calls.size();
            sawToolCalls[0] |= !calls.isEmpty();
            calls.forEach(c -> out.add(new ChatChunk.ToolCallReady(c)));
            if (chunk.path("done").asBoolean(false)) {
                out.add(new ChatChunk.Finished(finishReason(Json.text(chunk.path("done_reason")), sawToolCalls[0]),
                        usage(chunk)));
            }
            return out.stream();
        });
    }

    @Override
    public EmbeddingResponse embed(EmbeddingRequest request) {
        ObjectNode body = Json.object();
        body.put("model", request.model());
        body.set("input", Json.strings(request.inputs()));
        if (request.dimensions() != null) {
            body.put("dimensions", request.dimensions());
        }
        Json.merge(body, settings.extraBody(request.model()), json);
        JsonNode response = http.postJson(URI.create(settings.url("/api/embed")), headers(), body);
        List<float[]> vectors = new ArrayList<>();
        for (JsonNode vector : response.path("embeddings")) {
            vectors.add(Json.floats(vector));
        }
        return new EmbeddingResponse(request.model(), vectors, Usage.tokens(response.path("prompt_eval_count").asInt(0), 0));
    }

    ObjectNode body(ChatRequest request, boolean stream) {
        ObjectNode body = Json.object();
        body.put("model", request.model());
        ArrayNode messages = body.putArray("messages");
        Map<String, String> toolNames = new HashMap<>();
        for (ChatMessage m : request.messages()) {
            ObjectNode node = Json.object().put("role", m.role().wire()).put("content", m.content());
            if (m.hasToolCalls()) {
                ArrayNode calls = node.putArray("tool_calls");
                for (ToolCall call : m.toolCalls()) {
                    toolNames.put(call.id(), call.name());
                    ObjectNode function = Json.object().put("name", call.name());
                    function.set("arguments", JsonArguments.object(json, call.arguments()));
                    calls.add(Json.object().set("function", function));
                }
            }
            if (m.toolCallId() != null && toolNames.containsKey(m.toolCallId())) {
                node.put("tool_name", toolNames.get(m.toolCallId()));
            }
            messages.add(node);
        }
        if (!request.tools().isEmpty() && request.toolChoice().mode() != com.jobradar.llmgateway.domain.ToolChoice.Mode.NONE) {
            ArrayNode tools = body.putArray("tools");
            for (ToolDefinition tool : request.tools()) {
                ObjectNode function = Json.object().put("name", tool.name()).put("description", tool.description());
                function.set("parameters", tool.parameters() == null ? Json.object().put("type", "object") : tool.parameters());
                tools.add(Json.object().put("type", "function").set("function", function));
            }
        }
        if (request.responseFormat() instanceof ResponseFormat.JsonSchema schema) {
            body.set("format", schema.schema());
        }
        ObjectNode options = Json.object();
        if (request.temperature() != null) {
            options.put("temperature", request.temperature());
        }
        if (request.maxTokens() != null) {
            options.put("num_predict", request.maxTokens());
        }
        if (!options.isEmpty()) {
            body.set("options", options);
        }
        body.put("stream", stream);
        Json.merge(body, settings.extraBody(request.model()), json);
        return body;
    }

    private List<ToolCall> toolCalls(JsonNode calls, int offset) {
        List<ToolCall> out = new ArrayList<>();
        int index = offset;
        for (JsonNode call : calls) {
            JsonNode function = call.path("function");
            String name = Json.text(function.path("name"));
            String id = Json.text(call.path("id"));
            out.add(new ToolCall(id.isEmpty() ? "call_" + index : id, name, JsonArguments.object(json, function.path("arguments"))));
            index++;
        }
        return out;
    }

    private Map<String, String> headers() {
        Map<String, String> headers = new LinkedHashMap<>(settings.headers());
        if (settings.hasKey()) {
            // A reverse proxy in front of Ollama may require one.
            headers.put("Authorization", "Bearer " + settings.apiKey());
        }
        return headers;
    }

    private static FinishReason finishReason(String reason, boolean hasToolCalls) {
        if (hasToolCalls) {
            return FinishReason.TOOL_CALLS;
        }
        return "length".equals(reason) ? FinishReason.LENGTH : FinishReason.STOP;
    }

    private static Usage usage(JsonNode response) {
        return Usage.tokens(response.path("prompt_eval_count").asInt(0), response.path("eval_count").asInt(0));
    }
}
