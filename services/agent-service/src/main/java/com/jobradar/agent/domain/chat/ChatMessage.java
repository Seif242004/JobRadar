package com.jobradar.agent.domain.chat;

import java.util.List;
import java.util.Objects;

/** One message sent to the model, in llm-gateway's provider-neutral shape. */
public record ChatMessage(ChatRole role, String content, List<ToolCall> toolCalls, String toolCallId) {

    public ChatMessage {
        Objects.requireNonNull(role, "role");
        content = content == null ? "" : content;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static ChatMessage system(String content) {
        return new ChatMessage(ChatRole.SYSTEM, content, List.of(), null);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage(ChatRole.USER, content, List.of(), null);
    }

    public static ChatMessage assistant(String content, List<ToolCall> toolCalls) {
        return new ChatMessage(ChatRole.ASSISTANT, content, toolCalls, null);
    }

    public static ChatMessage tool(String toolCallId, String content) {
        return new ChatMessage(ChatRole.TOOL, content, List.of(), toolCallId);
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }

    /** Approximate size in tokens, counting tool-call names and arguments too. */
    public int approxTokens() {
        int chars = content.length();
        for (ToolCall call : toolCalls) {
            chars += call.name().length() + (call.arguments() == null ? 0 : call.arguments().toString().length());
        }
        return TokenEstimator.tokens(chars) + 4; // role and framing overhead
    }
}
