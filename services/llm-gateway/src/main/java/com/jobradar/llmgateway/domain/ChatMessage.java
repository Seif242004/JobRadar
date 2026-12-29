package com.jobradar.llmgateway.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * One message in a provider-neutral conversation.
 *
 * @param role       who wrote it
 * @param content    the text; may be empty for an assistant message that only calls tools
 * @param toolCalls  tools the assistant asked to call (assistant messages only)
 * @param toolCallId for {@link Role#TOOL} messages: which call this message answers
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ChatMessage(Role role, String content, List<ToolCall> toolCalls, String toolCallId) {

    public ChatMessage {
        Objects.requireNonNull(role, "role");
        content = content == null ? "" : content;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static ChatMessage system(String content) {
        return new ChatMessage(Role.SYSTEM, content, List.of(), null);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage(Role.USER, content, List.of(), null);
    }

    public static ChatMessage assistant(String content) {
        return new ChatMessage(Role.ASSISTANT, content, List.of(), null);
    }

    public static ChatMessage assistant(String content, List<ToolCall> toolCalls) {
        return new ChatMessage(Role.ASSISTANT, content, toolCalls, null);
    }

    public static ChatMessage tool(String toolCallId, String content) {
        return new ChatMessage(Role.TOOL, content, List.of(), toolCallId);
    }

    /** The same message without email addresses, phone numbers and profile links. Tool calls are the model's own words. */
    public ChatMessage withoutContactDetails() {
        String hidden = ContactDetails.hide(content);
        return hidden.equals(content) ? this : new ChatMessage(role, hidden, toolCalls, toolCallId);
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }
}
