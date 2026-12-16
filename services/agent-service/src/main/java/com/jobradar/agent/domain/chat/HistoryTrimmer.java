package com.jobradar.agent.domain.chat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Fits earlier turns of a conversation into a token budget and repairs what a cancelled run can leave
 * behind, so the next request is always a valid conversation for every provider.
 *
 * <p>History is cut at turn boundaries (a turn starts at a user message), newest turns kept: a turn cut
 * in the middle could leave a tool result without the call that produced it, which providers reject.
 */
public final class HistoryTrimmer {

    private HistoryTrimmer() {}

    /**
     * @param history earlier messages, oldest first, without the system prompt or the new user message
     * @param budget  approximate tokens the history may use
     */
    public static List<ChatMessage> trim(List<ChatMessage> history, int budget) {
        List<List<ChatMessage>> turns = splitIntoTurns(repair(history));
        List<List<ChatMessage>> kept = new ArrayList<>();
        int used = 0;
        for (int i = turns.size() - 1; i >= 0; i--) {
            int size = turns.get(i).stream().mapToInt(ChatMessage::approxTokens).sum();
            if (used + size > budget) {
                break;
            }
            used += size;
            kept.addFirst(turns.get(i));
        }
        return kept.stream().flatMap(List::stream).toList();
    }

    /**
     * Drops tool calls that never got a result (the run was cancelled mid-tool) and tool results whose call
     * is not in an earlier assistant message. An assistant message left with neither text nor calls goes.
     */
    static List<ChatMessage> repair(List<ChatMessage> history) {
        Set<String> answered = new HashSet<>();
        for (ChatMessage m : history) {
            if (m.role() == ChatRole.TOOL && m.toolCallId() != null) {
                answered.add(m.toolCallId());
            }
        }
        Set<String> called = new HashSet<>();
        List<ChatMessage> repaired = new ArrayList<>();
        for (ChatMessage m : history) {
            switch (m.role()) {
                case ASSISTANT -> {
                    List<ToolCall> calls = m.toolCalls().stream().filter(c -> answered.contains(c.id())).toList();
                    calls.forEach(c -> called.add(c.id()));
                    if (!calls.isEmpty() || !m.content().isBlank()) {
                        repaired.add(new ChatMessage(ChatRole.ASSISTANT, m.content(), calls, null));
                    }
                }
                case TOOL -> {
                    if (m.toolCallId() != null && called.contains(m.toolCallId())) {
                        repaired.add(m);
                    }
                }
                case SYSTEM -> { /* never part of stored history */ }
                case USER -> repaired.add(m);
            }
        }
        return repaired;
    }

    private static List<List<ChatMessage>> splitIntoTurns(List<ChatMessage> messages) {
        List<List<ChatMessage>> turns = new ArrayList<>();
        List<ChatMessage> current = null;
        for (ChatMessage m : messages) {
            if (m.role() == ChatRole.USER || current == null) {
                current = new ArrayList<>();
                turns.add(current);
            }
            current.add(m);
        }
        return turns;
    }
}
