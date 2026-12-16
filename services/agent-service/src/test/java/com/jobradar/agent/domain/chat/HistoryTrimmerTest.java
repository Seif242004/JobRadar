package com.jobradar.agent.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

class HistoryTrimmerTest {

    private static ToolCall call(String id) {
        return new ToolCall(id, "list_matches", JsonNodeFactory.instance.objectNode());
    }

    @Test
    void keepsTheNewestWholeTurnsThatFitTheBudget() {
        List<ChatMessage> history = List.of(
                ChatMessage.user("first question " + "x".repeat(400)),
                ChatMessage.assistant("first answer", List.of()),
                ChatMessage.user("second question"),
                ChatMessage.assistant("", List.of(call("c1"))),
                ChatMessage.tool("c1", "result"),
                ChatMessage.assistant("second answer", List.of()));

        List<ChatMessage> trimmed = HistoryTrimmer.trim(history, 40);

        assertThat(trimmed).extracting(ChatMessage::content)
                .containsExactly("second question", "", "result", "second answer");
    }

    @Test
    void neverStartsInTheMiddleOfATurn() {
        List<ChatMessage> history = List.of(
                ChatMessage.user("q"),
                ChatMessage.assistant("", List.of(call("c1"))),
                ChatMessage.tool("c1", "r".repeat(1000)),
                ChatMessage.assistant("a", List.of()));

        assertThat(HistoryTrimmer.trim(history, 50)).isEmpty();
    }

    @Test
    void dropsToolCallsThatNeverGotAResultAndOrphanResults() {
        // A run cancelled between the call and its result; and a result whose call was lost.
        List<ChatMessage> history = List.of(
                ChatMessage.user("q"),
                ChatMessage.assistant("", List.of(call("c1"), call("c2"))),
                ChatMessage.tool("c1", "one"),
                ChatMessage.tool("zz", "orphan"),
                ChatMessage.assistant("", List.of(call("c3"))));

        List<ChatMessage> repaired = HistoryTrimmer.repair(history);

        assertThat(repaired).hasSize(3);
        assertThat(repaired.get(1).toolCalls()).extracting(ToolCall::id).containsExactly("c1");
        assertThat(repaired.get(2).toolCallId()).isEqualTo("c1");
    }

    @Test
    void anEmptyHistoryStaysEmpty() {
        assertThat(HistoryTrimmer.trim(List.of(), 1000)).isEmpty();
    }

    @Test
    void tokenEstimateIsCharactersOverFourRoundedUp() {
        assertThat(TokenEstimator.tokens("abcd")).isEqualTo(1);
        assertThat(TokenEstimator.tokens("abcde")).isEqualTo(2);
        assertThat(TokenEstimator.tokens((String) null)).isZero();
        assertThat(TokenEstimator.chars(10)).isEqualTo(40);
    }
}
