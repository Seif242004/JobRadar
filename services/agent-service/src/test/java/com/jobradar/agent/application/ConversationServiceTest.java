package com.jobradar.agent.application;

import static com.jobradar.agent.testing.ScriptedLlmClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.application.tool.ToolRegistry;
import com.jobradar.agent.application.view.ConversationView;
import com.jobradar.agent.application.view.MessageView;
import com.jobradar.agent.domain.AgentRun;
import com.jobradar.agent.domain.AgentStep;
import com.jobradar.agent.domain.Conversation;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.Message;
import com.jobradar.agent.domain.StepKind;
import com.jobradar.agent.domain.StoredToolCall;
import com.jobradar.agent.domain.StoredToolResult;
import com.jobradar.agent.testing.InMemoryStore;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConversationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    private static final UUID USER = UUID.randomUUID();

    private final InMemoryStore store = new InMemoryStore();
    private final ConversationService service = new ConversationService(store.conversations, store.messages,
            store.runs, store.steps, new ToolRegistry(List.of()), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void createsWithADefaultTitleAndAcceptsTheFrontendsModeName() {
        ConversationView general = service.create(USER, null, null);
        ConversationView builder = service.create(USER, "My CV", "CV_BUILDER");
        ConversationView aliased = service.create(USER, null, "DEFAULT");

        assertThat(general.title()).isEqualTo("New conversation");
        assertThat(general.mode()).isEqualTo("GENERAL");
        assertThat(builder.mode()).isEqualTo("CV_BUILDER");
        assertThat(aliased.mode()).isEqualTo("GENERAL");
        assertThatThrownBy(() -> service.create(USER, null, "GODMODE"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(400));
    }

    @Test
    void listsNewestFirstWithACursor() {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Conversation c = Conversation.start(UUID.randomUUID(), USER, "c" + i, ConversationMode.GENERAL,
                    NOW.minusSeconds(100 - i));
            ids.add(store.conversations.save(c).id());
        }
        store.conversations.save(Conversation.start(UUID.randomUUID(), UUID.randomUUID(), "theirs",
                ConversationMode.GENERAL, NOW));

        CursorPage<ConversationView> first = service.list(USER, null, 3);
        CursorPage<ConversationView> second = service.list(USER, first.nextCursor(), 3);

        assertThat(first.items()).extracting(ConversationView::title).containsExactly("c4", "c3", "c2");
        assertThat(second.items()).extracting(ConversationView::title).containsExactly("c1", "c0");
        assertThat(second.nextCursor()).isNull();
        assertThatThrownBy(() -> service.list(USER, "bm90LWEtY3Vyc29y", 3))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(400));
    }

    @Test
    void foldsOneRunIntoOneAssistantMessageWithItsToolResults() {
        Conversation c = store.conversations.save(Conversation.start(UUID.randomUUID(), USER, null,
                ConversationMode.GENERAL, NOW));
        UUID run = UUID.randomUUID();
        store.messages.save(Message.user(UUID.randomUUID(), c.id(), run, "hot backend jobs?", NOW));
        store.messages.save(Message.assistant(UUID.randomUUID(), c.id(), run, "Let me search.",
                List.of(new StoredToolCall("c1", "search_postings", json("{\"query\": \"backend\"}"))), NOW));
        store.messages.save(Message.tool(UUID.randomUUID(), c.id(), run, "c1", "search_postings", "<tool_result>…",
                new StoredToolResult(true, "2 postings", json("{\"items\": [{\"postingId\": \"p1\"}]}")), NOW));
        store.messages.save(Message.assistant(UUID.randomUUID(), c.id(), run, "Here are two.", List.of(), NOW));

        List<MessageView> messages = service.get(USER, c.id()).messages();

        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).role()).isEqualTo("user");
        MessageView answer = messages.get(1);
        assertThat(answer.role()).isEqualTo("assistant");
        assertThat(answer.content()).isEqualTo("Let me search.\n\nHere are two.");
        assertThat(answer.toolCalls()).singleElement().satisfies(call -> assertThat(call.id()).isEqualTo("c1"));
        assertThat(answer.toolResults()).singleElement().satisfies(result -> {
            assertThat(result.ok()).isTrue();
            assertThat(result.summary()).isEqualTo("2 postings");
            assertThat(result.result().path("items").get(0).path("postingId").asString()).isEqualTo("p1");
        });
    }

    @Test
    void readsARunTraceOnlyThroughItsOwnConversation() {
        Conversation c = store.conversations.save(Conversation.start(UUID.randomUUID(), USER, null,
                ConversationMode.GENERAL, NOW));
        AgentRun run = store.runs.save(AgentRun.start(UUID.randomUUID(), c.id(), USER, "agent-system.v1", NOW));
        store.steps.save(AgentStep.of(UUID.randomUUID(), run.id(), 1, StepKind.TOOL, "list_matches", json("{}"),
                json("{}"), 12, null, NOW));
        store.steps.save(AgentStep.of(UUID.randomUUID(), run.id(), 0, StepKind.LLM, "llm", json("{}"), json("{}"),
                800, null, NOW));

        assertThat(service.run(USER, c.id(), run.id()).trace()).extracting(s -> s.name())
                .containsExactly("llm", "list_matches");
        assertThatThrownBy(() -> service.run(UUID.randomUUID(), c.id(), run.id()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> service.run(USER, c.id(), UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
    }

    @Test
    void deletesOnlyTheOwnersConversation() {
        Conversation c = store.conversations.save(Conversation.start(UUID.randomUUID(), USER, null,
                ConversationMode.GENERAL, NOW));
        store.messages.save(Message.user(UUID.randomUUID(), c.id(), null, "hi", NOW));

        assertThatThrownBy(() -> service.delete(UUID.randomUUID(), c.id())).isInstanceOf(ApiException.class);
        service.delete(USER, c.id());

        assertThat(store.conversationRows).isEmpty();
        assertThat(store.messageRows).isEmpty();
    }
}
