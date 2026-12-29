package com.jobradar.llmgateway.infra.provider.openai;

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
import com.jobradar.llmgateway.domain.ToolChoice;
import com.jobradar.llmgateway.domain.ToolDefinition;
import com.jobradar.llmgateway.domain.Usage;
import com.jobradar.llmgateway.infra.provider.Json;
import com.jobradar.llmgateway.infra.provider.JsonArguments;
import com.jobradar.llmgateway.infra.provider.ProviderHttp;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import com.jobradar.llmgateway.infra.provider.SseEvent;
import com.jobradar.llmgateway.infra.provider.ToolCallAccumulator;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The OpenAI Chat Completions and Embeddings wire protocol, which most of the industry speaks: OpenAI,
 * Azure OpenAI, Groq, Mistral, DeepSeek, xAI, Together, Fireworks, OpenRouter, Perplexity, Cerebras,
 * NVIDIA NIM, vLLM, LM Studio and Ollama's {@code /v1}. Differences between them are configuration:
 *
 * <ul>
 *   <li>{@code auth}: {@code bearer} (default), {@code api-key} (Azure's header) or {@code none}</li>
 *   <li>{@code deployment-path}: Azure puts the deployment in the path ({@code …/deployments/{model}/chat/completions})</li>
 *   <li>{@code api-version}: appended as a query parameter (Azure)</li>
 *   <li>{@code json-mode}: {@code json_schema} (default) or {@code json_object} for servers without structured outputs</li>
 *   <li>{@code stream-usage}: ask for a final usage chunk (default true)</li>
 *   <li>{@code max-tokens-field}: {@code max_tokens} (default) or {@code max_completion_tokens}</li>
 * </ul>
 */
public class OpenAiCompatibleProvider implements ChatProvider, EmbeddingProvider {

    private static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(EnumSet.of(
            Capability.CHAT, Capability.TOOLS, Capability.JSON, Capability.VISION, Capability.STREAMING,
            Capability.EMBEDDING));

    private final ProviderSettings settings;
    private final ProviderHttp http;
    private final JsonMapper json;

    public OpenAiCompatibleProvider(ProviderSettings settings, JsonMapper json) {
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
        JsonNode response = http.postJson(uri(request.model(), "/chat/completions"), headers(), body(request, false));
        JsonNode choice = response.path("choices").path(0);
        if (choice.isMissingNode()) {
            throw ProviderException.protocol(id(), "answered without choices");
        }
        JsonNode message = choice.path("message");
        List<ToolCall> toolCalls = new ArrayList<>();
        int index = 0;
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode function = call.path("function");
            JsonNode arguments = function.path("arguments");
            String id = Json.text(call.path("id"));
            toolCalls.add(new ToolCall(id.isEmpty() ? "call_" + index : id, Json.text(function.path("name")),
                    arguments.isString() ? JsonArguments.parse(json, arguments.asString()) : JsonArguments.object(json, arguments)));
            index++;
        }
        FinishReason finish = finishReason(Json.text(choice.path("finish_reason")), !toolCalls.isEmpty());
        return new ChatResponse(Json.text(response.path("id")), Json.text(response.path("model")),
                ChatMessage.assistant(withoutThinking(content(message.path("content"))), toolCalls), finish, usage(response.path("usage")));
    }

    @Override
    public Stream<ChatChunk> stream(ChatRequest request) {
        Stream<String> lines = http.postForLines(uri(request.model(), "/chat/completions"), headers(), body(request, true),
                "text/event-stream");
        StreamState state = new StreamState();
        return Stream.concat(SseEvent.events(lines).flatMap(state::onEvent), Stream.of(state).flatMap(StreamState::finish));
    }

    @Override
    public EmbeddingResponse embed(EmbeddingRequest request) {
        ObjectNode body = Json.object();
        body.put("model", request.model());
        body.set("input", Json.strings(request.inputs()));
        body.put("encoding_format", "float");
        if (request.dimensions() != null) {
            body.put("dimensions", request.dimensions());
        }
        Json.merge(body, settings.extraBody(request.model()), json);
        JsonNode response = http.postJson(uri(request.model(), "/embeddings"), headers(), body);
        // Items carry their input index and are not guaranteed to come back in order.
        float[][] vectors = new float[request.inputs().size()][];
        int position = 0;
        for (JsonNode item : response.path("data")) {
            int index = item.path("index").asInt(position++);
            if (index < 0 || index >= vectors.length) {
                throw ProviderException.protocol(id(), "returned an embedding for an unknown input");
            }
            vectors[index] = Json.floats(item.path("embedding"));
        }
        for (float[] v : vectors) {
            if (v == null) {
                throw ProviderException.protocol(id(), "returned fewer embeddings than inputs");
            }
        }
        JsonNode usage = response.path("usage");
        int tokens = usage.path("prompt_tokens").asInt(usage.path("total_tokens").asInt(0));
        return new EmbeddingResponse(Json.text(response.path("model")), List.of(vectors), Usage.tokens(tokens, 0));
    }

    ObjectNode body(ChatRequest request, boolean stream) {
        ObjectNode body = Json.object();
        body.put("model", request.model());
        ArrayNode messages = body.putArray("messages");
        boolean jsonObjectMode = request.responseFormat() instanceof ResponseFormat.JsonSchema
                && "json_object".equals(settings.option("json-mode", "json_schema"));
        if (jsonObjectMode && request.responseFormat() instanceof ResponseFormat.JsonSchema schema) {
            // Servers without structured outputs still accept json_object; the schema goes in the prompt.
            messages.add(Json.object().put("role", "system").put("content",
                    "Reply with a single JSON object that matches this JSON Schema, and nothing else:\n"
                            + json.writeValueAsString(schema.schema())));
        }
        for (ChatMessage m : request.messages()) {
            messages.add(message(m));
        }
        if (!request.tools().isEmpty()) {
            ArrayNode tools = body.putArray("tools");
            for (ToolDefinition tool : request.tools()) {
                ObjectNode function = Json.object().put("name", tool.name()).put("description", tool.description());
                function.set("parameters", tool.parameters() == null ? Json.object().put("type", "object") : tool.parameters());
                tools.add(Json.object().put("type", "function").set("function", function));
            }
            switch (request.toolChoice().mode()) {
                case AUTO -> { }
                case NONE -> body.put("tool_choice", "none");
                case REQUIRED -> body.put("tool_choice", "required");
                case TOOL -> body.set("tool_choice", Json.object().put("type", "function")
                        .set("function", Json.object().put("name", request.toolChoice().name())));
            }
        }
        if (request.responseFormat() instanceof ResponseFormat.JsonSchema schema) {
            if (jsonObjectMode) {
                body.set("response_format", Json.object().put("type", "json_object"));
            } else {
                ObjectNode jsonSchema = Json.object().put("name", schema.name());
                jsonSchema.set("schema", schema.schema());
                body.set("response_format", Json.object().put("type", "json_schema").set("json_schema", jsonSchema));
            }
        }
        if (request.temperature() != null) {
            body.put("temperature", request.temperature());
        }
        if (request.maxTokens() != null) {
            body.put(settings.option("max-tokens-field", "max_tokens"), request.maxTokens());
        }
        if (stream) {
            body.put("stream", true);
            if (settings.flag("stream-usage", true)) {
                body.set("stream_options", Json.object().put("include_usage", true));
            }
        }
        Json.merge(body, settings.extraBody(request.model()), json);
        return body;
    }

    private ObjectNode message(ChatMessage m) {
        ObjectNode node = Json.object().put("role", m.role().wire());
        switch (m.role()) {
            case TOOL -> {
                node.put("tool_call_id", m.toolCallId());
                node.put("content", m.content());
            }
            case ASSISTANT -> {
                if (m.content().isEmpty() && m.hasToolCalls()) {
                    node.putNull("content");
                } else {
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
        return node;
    }

    private URI uri(String model, String path) {
        StringBuilder url = new StringBuilder(settings.baseUrl());
        if (settings.flag("deployment-path", false)) {
            url.append('/').append(URLEncoder.encode(model, StandardCharsets.UTF_8));
        }
        url.append(path);
        String apiVersion = settings.option("api-version", null);
        if (apiVersion != null) {
            url.append("?api-version=").append(URLEncoder.encode(apiVersion, StandardCharsets.UTF_8));
        }
        return URI.create(url.toString());
    }

    private Map<String, String> headers() {
        Map<String, String> headers = new LinkedHashMap<>(settings.headers());
        if (settings.hasKey()) {
            switch (settings.option("auth", "bearer").toLowerCase(Locale.ROOT)) {
                case "api-key" -> headers.put("api-key", settings.apiKey());
                case "none" -> { }
                default -> headers.put("Authorization", "Bearer " + settings.apiKey());
            }
        }
        return headers;
    }

    /** A server without a reasoning parser puts the model's thinking in front of the answer, in these tags. */
    private static final Pattern THINKING = Pattern.compile("^\\s*<think>.*?</think>\\s*", Pattern.DOTALL);

    /**
     * Only the answer. Thinking that comes in its own field ({@code reasoning_content}) is never read, here or in
     * a stream, so it can't end up in a CV or an email.
     */
    private static String withoutThinking(String content) {
        return content.contains("</think>") ? THINKING.matcher(content).replaceFirst("") : content;
    }

    private static String content(JsonNode content) {
        if (content.isString()) {
            return content.asString();
        }
        // A few servers return content as an array of typed parts.
        StringBuilder text = new StringBuilder();
        for (JsonNode part : content) {
            text.append(Json.text(part.path("text")));
        }
        return text.toString();
    }

    static FinishReason finishReason(String reason, boolean hasToolCalls) {
        if (hasToolCalls) {
            return FinishReason.TOOL_CALLS;
        }
        return switch (reason) {
            case "length", "max_tokens" -> FinishReason.LENGTH;
            case "tool_calls", "function_call" -> FinishReason.TOOL_CALLS;
            case "content_filter" -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.STOP;
        };
    }

    private static Usage usage(JsonNode usage) {
        return Usage.tokens(usage.path("prompt_tokens").asInt(0), usage.path("completion_tokens").asInt(0));
    }

    /** Per-stream state: partial tool calls, the finish reason and the final usage chunk. */
    private final class StreamState {
        private final ToolCallAccumulator toolCalls = new ToolCallAccumulator(json);
        private String finishReason = "";
        private Usage usage;
        private boolean finished;
        private boolean sawToolCalls;

        Stream<ChatChunk> onEvent(SseEvent event) {
            if (finished) {
                return Stream.empty();
            }
            if ("[DONE]".equals(event.data().trim())) {
                return finish();
            }
            JsonNode chunk = http.parse(event.data());
            if (chunk.has("error")) {
                throw new ProviderException(id(), ProviderException.Kind.SERVER_ERROR, 0,
                        id() + " failed mid-stream: " + Json.text(chunk.path("error").path("message")));
            }
            if (chunk.path("usage").isObject()) {
                usage = OpenAiCompatibleProvider.usage(chunk.path("usage"));
            }
            List<ChatChunk> out = new ArrayList<>(1);
            JsonNode choice = chunk.path("choices").path(0);
            JsonNode delta = choice.path("delta");
            String text = Json.text(delta.path("content"));
            if (!text.isEmpty()) {
                out.add(new ChatChunk.Token(text));
            }
            int position = 0;
            for (JsonNode call : delta.path("tool_calls")) {
                int index = call.path("index").asInt(position++);
                sawToolCalls = true;
                toolCalls.start(index, Json.text(call.path("id")), Json.text(call.path("function").path("name")));
                JsonNode arguments = call.path("function").path("arguments");
                toolCalls.append(index, arguments.isString() ? arguments.asString()
                        : arguments.isMissingNode() || arguments.isNull() ? null : json.writeValueAsString(arguments));
            }
            String reason = Json.text(choice.path("finish_reason"));
            if (!reason.isEmpty()) {
                finishReason = reason;
            }
            return out.stream();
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
