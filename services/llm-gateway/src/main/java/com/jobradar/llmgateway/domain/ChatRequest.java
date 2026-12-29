package com.jobradar.llmgateway.domain;

import java.util.List;
import java.util.Objects;

/**
 * A provider-neutral chat completion request for one concrete model. The router fills in {@link #model()}
 * for each candidate it tries; adapters translate everything else to their wire protocol.
 *
 * @param model          the provider's model id (for example {@code llama-3.3-70b-versatile}); null until routed
 * @param messages       the conversation so far
 * @param tools          functions the model may call
 * @param toolChoice     whether a tool must be called
 * @param responseFormat text or JSON matching a schema
 * @param temperature    sampling temperature; null leaves the provider default
 * @param maxTokens      cap on generated tokens; null leaves the provider default
 */
public record ChatRequest(String model, List<ChatMessage> messages, List<ToolDefinition> tools, ToolChoice toolChoice,
        ResponseFormat responseFormat, Double temperature, Integer maxTokens) {

    public ChatRequest {
        messages = List.copyOf(Objects.requireNonNull(messages, "messages"));
        tools = tools == null ? List.of() : List.copyOf(tools);
        toolChoice = toolChoice == null ? ToolChoice.AUTO : toolChoice;
        responseFormat = responseFormat == null ? ResponseFormat.TEXT : responseFormat;
    }

    public static ChatRequest of(List<ChatMessage> messages) {
        return new ChatRequest(null, messages, List.of(), null, null, null, null);
    }

    public ChatRequest withModel(String modelId) {
        return new ChatRequest(modelId, messages, tools, toolChoice, responseFormat, temperature, maxTokens);
    }

    /** The same request without email addresses, phone numbers and profile links in any message. */
    public ChatRequest withoutContactDetails() {
        return new ChatRequest(model, messages.stream().map(ChatMessage::withoutContactDetails).toList(), tools,
                toolChoice, responseFormat, temperature, maxTokens);
    }

    public boolean usesTools() {
        return !tools.isEmpty() && toolChoice.mode() != ToolChoice.Mode.NONE;
    }

    public boolean wantsJson() {
        return responseFormat instanceof ResponseFormat.JsonSchema;
    }

    /** Text after the last user message, used by deterministic providers and for cost estimates. */
    public String lastUserText() {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).role() == Role.USER) {
                return messages.get(i).content();
            }
        }
        return "";
    }

    /** Characters across all messages and tool schemas; a provider-independent size proxy. */
    public int approximateCharacters() {
        int chars = 0;
        for (ChatMessage m : messages) {
            chars += m.content().length();
            for (ToolCall call : m.toolCalls()) {
                chars += call.name().length() + (call.arguments() == null ? 0 : call.arguments().toString().length());
            }
        }
        for (ToolDefinition tool : tools) {
            chars += tool.name().length() + tool.description().length()
                    + (tool.parameters() == null ? 0 : tool.parameters().toString().length());
        }
        return chars;
    }
}
