package com.jobradar.llmgateway.application;

import static com.jobradar.llmgateway.application.Fakes.model;
import static com.jobradar.llmgateway.application.Fakes.registered;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.llmgateway.application.Fakes.BudgetLimitsSpec;
import com.jobradar.llmgateway.application.Fakes.Harness;
import com.jobradar.llmgateway.application.Fakes.ScriptedProvider;
import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ToolCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatServiceTest {

    private final ScriptedProvider first = new ScriptedProvider("first");
    private final ScriptedProvider second = new ScriptedProvider("second");
    private final Harness h = new Harness(
            List.of(registered(first, true, model("first", "a", 1, 2)), registered(second, true, model("second", "b", 0, 0))),
            Map.of("fast", List.of("first/a", "second/b")), BudgetLimitsSpec.NONE);
    private final UUID user = UUID.randomUUID();

    private static ChatRequest deterministic(String text) {
        return new ChatRequest(null, List.of(ChatMessage.user(text)), List.of(), null, null, 0.0, null);
    }

    @Test
    void cachesDeterministicAnswersAndServesThemWithoutCallingProviders() {
        first.answers("cached answer");

        ChatResult miss = h.chat.chat(new ChatCommand("fast", user, "test", deterministic("What is Java?")));
        ChatResult hit = h.chat.chat(new ChatCommand("fast", user, "other", deterministic("  What is Java?  \r\n")));

        assertThat(miss.cached()).isFalse();
        assertThat(hit.cached()).isTrue();
        assertThat(hit.message().content()).isEqualTo("cached answer");
        assertThat(hit.provider()).isEqualTo("first");
        assertThat(hit.attempts()).isEmpty();
        assertThat(first.chatRequests).hasSize(1);
        assertThat(h.ledger.records).hasSize(2);
        assertThat(h.ledger.records.get(1).cached()).isTrue();
        assertThat(h.ledger.records.get(1).costUsd()).isZero();
    }

    @Test
    void sendsNoContactDetailsInAnyMessage() {
        ChatRequest request = new ChatRequest(null, List.of(ChatMessage.system("CV of nour@example.com"),
                ChatMessage.user("call +20 100 000 0000"), ChatMessage.tool("t1", "{\"to\":\"hr@example.com\"}")),
                List.of(), null, null, null, null);
        // The history of a tool call needs a model with tools, so ask without that message first.
        h.chat.chat(new ChatCommand("fast", user, "test", new ChatRequest(null, request.messages().subList(0, 2), List.of(),
                null, null, null, null)));

        assertThat(first.chatRequests.getFirst().messages()).extracting(ChatMessage::content)
                .containsExactly("CV of [contact hidden]", "call [contact hidden]");
        assertThat(request.withoutContactDetails().messages().getLast().content()).isEqualTo("{\"to\":\"[contact hidden]\"}");
    }

    @Test
    void doesNotCacheNonDeterministicRequests() {
        ChatRequest warm = new ChatRequest(null, List.of(ChatMessage.user("hi")), List.of(), null, null, 0.7, null);

        h.chat.chat(new ChatCommand("fast", user, "test", warm));
        h.chat.chat(new ChatCommand("fast", user, "test", warm));

        assertThat(first.chatRequests).hasSize(2);
        assertThat(h.cache.chats).isEmpty();
    }

    @Test
    void rejectsInvalidRequestsBeforeRouting() {
        ChatRequest orphanTool = new ChatRequest(null, List.of(new ChatMessage(com.jobradar.llmgateway.domain.Role.TOOL,
                "result", List.of(), null)), List.of(), null, null, null, null);

        assertThatThrownBy(() -> h.chat.chat(new ChatCommand("fast", user, "t", orphanTool)))
                .isInstanceOf(LlmGatewayException.class).hasMessageContaining("toolCallId");
        assertThatThrownBy(() -> h.chat.chat(new ChatCommand("fast", user, "t",
                new ChatRequest(null, List.of(), List.of(), null, null, null, null))))
                .isInstanceOf(LlmGatewayException.class).hasMessageContaining("messages");
        assertThat(first.chatRequests).isEmpty();
    }

    @Test
    void streamsTokensFallsBackBeforeTheFirstTokenAndReportsDone() {
        first.fails(ProviderException.fromStatus("first", 429, null));
        second.answers("Hello there");
        RecordingListener listener = new RecordingListener();

        h.chat.stream(new ChatCommand("fast", user, "test", deterministic("hi")), listener);

        assertThat(listener.tokens).containsExactly("He", "llo there");
        assertThat(listener.error).isNull();
        assertThat(listener.done).isNotNull();
        assertThat(listener.done.provider()).isEqualTo("second");
        assertThat(listener.done.message().content()).isEqualTo("Hello there");
        assertThat(listener.done.attempts()).hasSize(2);
        assertThat(h.ledger.records).extracting(r -> r.outcome()).containsExactly("rate_limited", "ok");
    }

    @Test
    void streamReportsAnErrorWhenNoCandidateIsLeft() {
        first.fails(ProviderException.fromStatus("first", 500, null));
        second.fails(ProviderException.fromStatus("second", 500, null));
        RecordingListener listener = new RecordingListener();

        h.chat.stream(new ChatCommand("fast", user, "test", deterministic("hi")), listener);

        assertThat(listener.done).isNull();
        assertThat(listener.error).isInstanceOf(LlmGatewayException.class);
    }

    @Test
    void clientDisconnectStillBillsWhatWasGenerated() {
        first.answers("Hello there");
        RecordingListener listener = new RecordingListener();
        listener.goneAfterFirstToken = true;

        h.chat.stream(new ChatCommand("fast", user, "test", deterministic("hi")), listener);

        assertThat(listener.done).isNull();
        assertThat(listener.error).isNull();
        assertThat(h.ledger.records).singleElement().satisfies(r -> assertThat(r.outcome()).isEqualTo("ok"));
    }

    static final class RecordingListener implements ChatStreamListener {
        final List<String> tokens = new ArrayList<>();
        final List<ToolCall> calls = new ArrayList<>();
        ChatResult done;
        RuntimeException error;
        boolean goneAfterFirstToken;

        @Override
        public void token(String text) {
            if (goneAfterFirstToken && !tokens.isEmpty()) {
                throw new ClientGoneException(null);
            }
            tokens.add(text);
        }

        @Override
        public void toolCall(ToolCall call) {
            calls.add(call);
        }

        @Override
        public void done(ChatResult result) {
            done = result;
        }

        @Override
        public void error(RuntimeException e) {
            error = e;
        }
    }
}
