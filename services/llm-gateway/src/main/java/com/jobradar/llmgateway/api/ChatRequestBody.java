package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.ChatCommand;
import com.jobradar.llmgateway.application.LlmGatewayException;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.Role;
import com.jobradar.llmgateway.domain.ToolCall;
import com.jobradar.llmgateway.domain.ToolChoice;
import com.jobradar.llmgateway.domain.ToolDefinition;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Body of {@code POST /v1/chat} and {@code /v1/chat/stream}.
 *
 * @param profile    a task profile ({@code fast}, {@code smart}, {@code cheap}, {@code local}) or a pinned
 *                   {@code provider/model}; defaults to {@code fast}
 * @param toolChoice {@code "auto"}, {@code "none"}, {@code "required"}, or {@code {"name": "tool"}} to force one
 */
public record ChatRequestBody(
        @Size(max = 200) String profile,
        UUID userId,
        @Size(max = 64) String purpose,
        @NotEmpty @Size(max = 500) List<@Valid @NotNull Message> messages,
        @Size(max = 128) List<@Valid @NotNull Tool> tools,
        JsonNode toolChoice,
        ResponseFormat responseFormat,
        @DecimalMin("0.0") @DecimalMax("2.0") Double temperature,
        @Positive @Max(1_000_000) Integer maxTokens) {

    public static final String DEFAULT_PROFILE = "fast";

    public record Message(@NotNull Role role, String content, List<@Valid @NotNull Call> toolCalls, String toolCallId) {}

    public record Call(String id, @NotBlank String name, JsonNode arguments) {}

    public record Tool(@NotBlank @Pattern(regexp = "^[a-zA-Z0-9_-]{1,64}$") String name, String description,
            JsonNode parameters) {}

    public ChatCommand toCommand() {
        List<ChatMessage> chatMessages = messages.stream()
                .map(m -> new ChatMessage(m.role(), m.content(), m.toolCalls() == null ? List.of()
                        : m.toolCalls().stream().map(c -> new ToolCall(c.id(), c.name(), c.arguments())).toList(),
                        m.toolCallId()))
                .toList();
        List<ToolDefinition> toolDefinitions = tools == null ? List.of()
                : tools.stream().map(t -> new ToolDefinition(t.name(), t.description(), t.parameters())).toList();
        ChatRequest request = new ChatRequest(null, chatMessages, toolDefinitions, toolChoice(toolChoice),
                responseFormat, temperature, maxTokens);
        return new ChatCommand(profile == null || profile.isBlank() ? DEFAULT_PROFILE : profile, userId, purpose, request);
    }

    static ToolChoice toolChoice(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return ToolChoice.AUTO;
        }
        if (node.isString()) {
            return switch (node.asString().toLowerCase(Locale.ROOT)) {
                case "auto" -> ToolChoice.AUTO;
                case "none" -> new ToolChoice(ToolChoice.Mode.NONE, null);
                case "required", "any" -> new ToolChoice(ToolChoice.Mode.REQUIRED, null);
                default -> throw LlmGatewayException.invalidRequest("toolChoice must be auto, none, required or {\"name\": …}");
            };
        }
        if (node.path("name").isString()) {
            return ToolChoice.tool(node.path("name").asString());
        }
        throw LlmGatewayException.invalidRequest("toolChoice must be auto, none, required or {\"name\": …}");
    }
}
