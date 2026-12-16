package com.jobradar.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One message of a conversation. A turn is stored as the model saw it: the user message, then for each
 * step an assistant message (text and/or tool calls) followed by one tool message per call, then the
 * final assistant answer. That makes the history replayable as-is on the next turn.
 */
@Entity
@Table(name = "message")
public class Message {

    @Id
    private UUID id;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "run_id")
    private UUID runId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MessageRole role;

    @Column(nullable = false)
    private String content;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tool_calls", nullable = false)
    private List<StoredToolCall> toolCalls = new ArrayList<>();

    @Column(name = "tool_call_id")
    private String toolCallId;

    @Column(name = "tool_name")
    private String toolName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tool_result")
    private StoredToolResult toolResult;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Message() {}

    public static Message user(UUID id, UUID conversationId, UUID runId, String content, Instant now) {
        return of(id, conversationId, runId, MessageRole.USER, content, List.of(), null, null, null, now);
    }

    public static Message assistant(UUID id, UUID conversationId, UUID runId, String content,
            List<StoredToolCall> toolCalls, Instant now) {
        return of(id, conversationId, runId, MessageRole.ASSISTANT, content, toolCalls, null, null, null, now);
    }

    /**
     * @param modelContent the result exactly as the model saw it (truncated, inside its data envelope), so a
     *                     later turn replays it unchanged
     * @param uiResult     the card payload the web app renders
     */
    public static Message tool(UUID id, UUID conversationId, UUID runId, String toolCallId, String toolName,
            String modelContent, StoredToolResult uiResult, Instant now) {
        return of(id, conversationId, runId, MessageRole.TOOL, modelContent, List.of(), toolCallId, toolName,
                uiResult, now);
    }

    private static Message of(UUID id, UUID conversationId, UUID runId, MessageRole role, String content,
            List<StoredToolCall> toolCalls, String toolCallId, String toolName, StoredToolResult toolResult,
            Instant now) {
        Message m = new Message();
        m.id = Objects.requireNonNull(id, "id");
        m.conversationId = Objects.requireNonNull(conversationId, "conversationId");
        m.runId = runId;
        m.role = role;
        m.content = content == null ? "" : content;
        m.toolCalls = toolCalls == null ? new ArrayList<>() : new ArrayList<>(toolCalls);
        m.toolCallId = toolCallId;
        m.toolName = toolName;
        m.toolResult = toolResult;
        m.createdAt = now;
        return m;
    }

    public UUID id() {
        return id;
    }

    public UUID conversationId() {
        return conversationId;
    }

    public UUID runId() {
        return runId;
    }

    public MessageRole role() {
        return role;
    }

    public String content() {
        return content;
    }

    public List<StoredToolCall> toolCalls() {
        return List.copyOf(toolCalls);
    }

    public String toolCallId() {
        return toolCallId;
    }

    public String toolName() {
        return toolName;
    }

    public StoredToolResult toolResult() {
        return toolResult;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
