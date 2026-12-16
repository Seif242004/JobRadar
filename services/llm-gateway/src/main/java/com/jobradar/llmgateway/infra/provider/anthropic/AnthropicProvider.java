package com.jobradar.llmgateway.infra.provider.anthropic;

import com.jobradar.llmgateway.application.port.ChatProvider;
import com.jobradar.llmgateway.application.port.ProviderCapabilities;
import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.Role;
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
 * Anthropic's Messages API. The translation differs from OpenAI in four ways: system messages go in a
 * top-level {@code system} field; tool calls and results are content blocks ({@code tool_use},
 * {@code tool_result}) and tool results travel in a user turn; consecutive turns of the same role must be
 * merged because roles have to alternate; and there is no JSON mode, so structured output is obtained by
 * forcing a single tool whose input schema is the requested schema and reading that tool's input back.
 */
public class AnthropicProvider implements ChatProvider {

    static final String JSON_TOOL = "structured_output";
    private static final int DEFAULT_MAX_TOKENS = 4096;
    private static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(EnumSet.of(
            Capability.CHAT, Capability.TOOLS, Capability.JSON, Capability.VISION, Capability.STREAMING));

    private final ProviderSettings settings;
    private final ProviderHttp http;
    private final JsonMapper json;

    public AnthropicProvider(ProviderSettings settings, JsonMapper json) {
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
        boolean forcedJson = forcedJson(request);
        JsonNode response = http.postJson(uri(), headers(), body(request, false));
        StringBuilder text = new StringBuilder();
        List<ToolCall> toolCalls = new ArrayList<>();
        for (JsonNode block : response.path("content")) {
            switch (Json.text(block.path("type"))) {
                case "text" -> text.append(Json.text(block.path("text")));
                case "tool_use" -> {
                    if (forcedJson && JSON_TOOL.equals(Json.text(block.path("name")))) {
                        text.append(json.writeValueAsString(block.path("input")));
                    } else {
                        toolCalls.add(new ToolCall(Json.text(block.path("id")), Json.text(block.path("name")),
                                block.path("input").isMissingNode() ? Json.object() : block.path("input")));
                    }
                }
                default -> { }
            }
        }
        JsonNode usage = response.path("usage");
        FinishReason finish = forcedJson ? FinishReason.STOP
                : finishReason(Json.text(response.path("stop_reason")), !toolCalls.isEmpty());
        return new ChatResponse(Json.text(response.path("id")), Json.text(response.path("model")),
                ChatMessage.assistant(text.toString(), toolCalls), finish,
                Usage.tokens(usage.path("input_tokens").asInt(0), usage.path("output_tokens").asInt(0)));
    }

    @Override
    public Stream<ChatChunk> stream(ChatRequest request) {
        Stream<String> lines = http.postForLines(uri(), headers(), body(request, true), "text/event-stream");
        StreamState state = new StreamState(forcedJson(request));
        return Stream.concat(SseEvent.events(lines).flatMap(state::onEvent), Stream.of(state).flatMap(StreamState::finish));
    }

    /** JSON output is forced through a tool only when the caller offers no tools of its own. */
    private static boolean forcedJson(ChatRequest request) {
        return request.wantsJson() && request.tools().isEmpty();
    }

    ObjectNode body(ChatRequest request, boolean stream) {
        ObjectNode body = Json.object();
        body.put("model", request.model());
        body.put("max_tokens", request.maxTokens() != null ? request.maxTokens() : DEFAULT_MAX_TOKENS);
        StringBuilder system = new StringBuilder();
        for (ChatMessage m : request.messages()) {
            if (m.role() == Role.SYSTEM && !m.content().isBlank()) {
                system.append(system.isEmpty() ? "" : "\n\n").append(m.content());
            }
        }
        if (request.wantsJson() && !forcedJson(request)
                && request.responseFormat() instanceof ResponseFormat.JsonSchema schema) {
            system.append(system.isEmpty() ? "" : "\n\n")
                    .append("When you give your final answer, reply with JSON matching this schema: ")
                    .append(json.writeValueAsString(schema.schema()));
        }
        if (!system.isEmpty()) {
            body.put("system", system.toString());
        }
        body.set("messages", messages(request.messages()));

        ArrayNode tools = Json.array();
        for (ToolDefinition tool : request.tools()) {
            ObjectNode t = Json.object().put("name", tool.name()).put("description", tool.description());
            t.set("input_schema", tool.parameters() == null ? Json.object().put("type", "object") : tool.parameters());
            tools.add(t);
        }
        if (forcedJson(request) && request.responseFormat() instanceof ResponseFormat.JsonSchema schema) {
            ObjectNode t = Json.object().put("name", JSON_TOOL)
                    .put("description", "Give the final answer as structured data (" + schema.name() + ").");
            t.set("input_schema", schema.schema());
            tools.add(t);
            body.set("tool_choice", Json.object().put("type", "tool").put("name", JSON_TOOL));
        } else if (!request.tools().isEmpty()) {
            switch (request.toolChoice().mode()) {
                case AUTO -> { }
                case NONE -> body.set("tool_choice", Json.object().put("type", "none"));
                case REQUIRED -> body.set("tool_choice", Json.object().put("type", "any"));
                case TOOL -> body.set("tool_choice", Json.object().put("type", "tool").put("name", request.toolChoice().name()));
            }
        }
        if (!tools.isEmpty()) {
            body.set("tools", tools);
        }
        if (request.temperature() != null) {
            body.put("temperature", Math.min(1.0, request.temperature()));
        }
        if (stream) {
            body.put("stream", true);
        }
        Json.merge(body, settings.extraBody(request.model()), json);
        return body;
    }

    /** Converts to alternating user/assistant turns of content blocks. */
    private ArrayNode messages(List<ChatMessage> messages) {
        ArrayNode out = Json.array();
        String currentRole = null;
        ArrayNode currentBlocks = null;
        for (ChatMessage m : messages) {
            if (m.role() == Role.SYSTEM) {
                continue;
            }
            String role = m.role() == Role.ASSISTANT ? "assistant" : "user";
            if (!role.equals(currentRole)) {
                currentBlocks = Json.array();
                out.add(Json.object().put("role", role).set("content", currentBlocks));
                currentRole = role;
            }
            switch (m.role()) {
                case TOOL -> currentBlocks.add(Json.object().put("type", "tool_result")
                        .put("tool_use_id", m.toolCallId()).put("content", m.content()));
                case ASSISTANT -> {
                    if (!m.content().isBlank()) {
                        currentBlocks.add(Json.object().put("type", "text").put("text", m.content()));
                    }
                    for (ToolCall call : m.toolCalls()) {
                        ObjectNode block = Json.object().put("type", "tool_use").put("id", call.id()).put("name", call.name());
                        block.set("input", JsonArguments.object(json, call.arguments()));
                        currentBlocks.add(block);
                    }
                }
                default -> currentBlocks.add(Json.object().put("type", "text").put("text", m.content()));
            }
        }
        return out;
    }

    private URI uri() {
        return URI.create(settings.url("/v1/messages"));
    }

    private Map<String, String> headers() {
        Map<String, String> headers = new LinkedHashMap<>(settings.headers());
        headers.put("x-api-key", settings.apiKey());
        headers.put("anthropic-version", settings.option("version", "2023-06-01"));
        return headers;
    }

    static FinishReason finishReason(String stopReason, boolean hasToolCalls) {
        if (hasToolCalls) {
            return FinishReason.TOOL_CALLS;
        }
        return switch (stopReason) {
            case "max_tokens" -> FinishReason.LENGTH;
            case "tool_use" -> FinishReason.TOOL_CALLS;
            case "refusal" -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.STOP;
        };
    }

    /**
     * Messages streaming: {@code message_start} (id, input tokens), {@code content_block_start} (text or
     * tool_use with id and name), {@code content_block_delta} (text_delta or input_json_delta),
     * {@code content_block_stop}, {@code message_delta} (stop reason, output tokens), {@code message_stop}.
     */
    private final class StreamState {
        private final boolean forcedJson;
        private final ToolCallAccumulator toolCalls = new ToolCallAccumulator(json);
        private final Map<Integer, String> blockTypes = new LinkedHashMap<>();
        private int inputTokens;
        private int outputTokens;
        private String stopReason = "";
        private boolean sawToolCalls;
        private boolean finished;

        StreamState(boolean forcedJson) {
            this.forcedJson = forcedJson;
        }

        Stream<ChatChunk> onEvent(SseEvent event) {
            if (finished) {
                return Stream.empty();
            }
            JsonNode data = http.parse(event.data());
            String type = event.event() != null ? event.event() : Json.text(data.path("type"));
            int index = data.path("index").asInt(0);
            switch (type) {
                case "message_start" -> {
                    JsonNode usage = data.path("message").path("usage");
                    inputTokens = usage.path("input_tokens").asInt(0);
                    outputTokens = usage.path("output_tokens").asInt(0);
                }
                case "content_block_start" -> {
                    JsonNode block = data.path("content_block");
                    String blockType = Json.text(block.path("type"));
                    if ("tool_use".equals(blockType) && forcedJson && JSON_TOOL.equals(Json.text(block.path("name")))) {
                        blockType = "json";
                    }
                    blockTypes.put(index, blockType);
                    if ("tool_use".equals(blockType)) {
                        sawToolCalls = true;
                        toolCalls.start(index, Json.text(block.path("id")), Json.text(block.path("name")));
                    }
                    if ("text".equals(blockType) && !Json.text(block.path("text")).isEmpty()) {
                        return Stream.of(new ChatChunk.Token(Json.text(block.path("text"))));
                    }
                }
                case "content_block_delta" -> {
                    JsonNode delta = data.path("delta");
                    switch (Json.text(delta.path("type"))) {
                        case "text_delta" -> {
                            return Stream.of(new ChatChunk.Token(Json.text(delta.path("text"))));
                        }
                        case "input_json_delta" -> {
                            String partial = Json.text(delta.path("partial_json"));
                            if ("json".equals(blockTypes.get(index))) {
                                // In forced-JSON mode the tool input is the answer, so it streams as text.
                                return partial.isEmpty() ? Stream.empty() : Stream.of(new ChatChunk.Token(partial));
                            }
                            toolCalls.append(index, partial);
                        }
                        default -> { }
                    }
                }
                case "content_block_stop" -> {
                    if ("tool_use".equals(blockTypes.get(index))) {
                        return toolCalls.drain(index).stream().map(ChatChunk.ToolCallReady::new);
                    }
                }
                case "message_delta" -> {
                    String reason = Json.text(data.path("delta").path("stop_reason"));
                    if (!reason.isEmpty()) {
                        stopReason = reason;
                    }
                    outputTokens = data.path("usage").path("output_tokens").asInt(outputTokens);
                }
                case "message_stop" -> {
                    return finish();
                }
                case "error" -> throw new ProviderException(id(), "overloaded_error".equals(
                        Json.text(data.path("error").path("type"))) ? ProviderException.Kind.RATE_LIMITED
                        : ProviderException.Kind.SERVER_ERROR, 0,
                        id() + " failed mid-stream: " + Json.text(data.path("error").path("message")));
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
            FinishReason reason = forcedJson ? FinishReason.STOP : finishReason(stopReason, sawToolCalls);
            out.add(new ChatChunk.Finished(reason, Usage.tokens(inputTokens, outputTokens)));
            return out.stream();
        }
    }
}
