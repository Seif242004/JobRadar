package com.jobradar.agent.application;

import static com.jobradar.agent.testing.ScriptedLlmClient.call;
import static com.jobradar.agent.testing.ScriptedLlmClient.calls;
import static com.jobradar.agent.testing.ScriptedLlmClient.json;
import static com.jobradar.agent.testing.ScriptedLlmClient.text;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.application.agent.AgentLoop;
import com.jobradar.agent.application.agent.RunListener;
import com.jobradar.agent.application.agent.RunOutcome;
import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.LlmException;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.prompt.PromptLibrary;
import com.jobradar.agent.application.prompt.SystemPrompts;
import com.jobradar.agent.application.tool.JsonSchemaValidator;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolExecutor;
import com.jobradar.agent.application.tool.ToolRegistry;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.AgentRun;
import com.jobradar.agent.domain.AgentStep;
import com.jobradar.agent.domain.Conversation;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.Message;
import com.jobradar.agent.domain.MessageRole;
import com.jobradar.agent.domain.RunStatus;
import com.jobradar.agent.domain.StepKind;
import com.jobradar.agent.domain.ToolRisk;
import com.jobradar.agent.domain.chat.ChatMessage;
import com.jobradar.agent.domain.chat.ChatRole;
import com.jobradar.agent.testing.InMemoryStore;
import com.jobradar.agent.testing.ScriptedLlmClient;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ChatServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    private static final UUID USER = UUID.randomUUID();

    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final InMemoryStore store = new InMemoryStore();
    private final ScriptedLlmClient llm = new ScriptedLlmClient();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final AgentSettings settings = new AgentSettings(null, null, 0, 0.2, 0, 0, 0, 0, 0, null, null, 3, null);

    @AfterEach
    void stop() {
        threads.shutdownNow();
    }

    private static final Tool STATS = new Tool() {
        @Override
        public String name() {
            return "application_stats";
        }

        @Override
        public String description() {
            return "stats";
        }

        @Override
        public JsonNode parameters() {
            return Schemas.parse("{\"type\": \"object\"}");
        }

        @Override
        public ToolRisk risk() {
            return ToolRisk.READ;
        }

        @Override
        public ToolResult execute(JsonNode arguments, ToolContext context) {
            return ToolResult.ok("3 proposed", json("{\"proposed\": 3}"));
        }
    };

    private ChatService service() {
        ToolRegistry registry = new ToolRegistry(List.of(STATS));
        AgentLoop loop = new AgentLoop(llm, registry,
                new ToolExecutor(registry, new JsonSchemaValidator(), threads, Duration.ofSeconds(5)), settings,
                JsonMapper.builder().build());
        ProfileApi profile = new ProfileApi() {
            @Override
            public JsonNode me() {
                return json("{\"preferences\": {\"cities\": [\"Cairo\"]}}");
            }

            @Override
            public JsonNode addBulletDrafts(UUID userId, JsonNode body) {
                throw new UnsupportedOperationException();
            }

            @Override
            public JsonNode suggest(UUID userId, JsonNode body) {
                throw new UnsupportedOperationException();
            }
        };
        SystemPrompts prompts = new SystemPrompts(new PromptLibrary(), profile, clock, ZoneId.of("Africa/Cairo"));
        return new ChatService(store.conversations, store.messages, store.runs, store.steps, loop, prompts, settings,
                clock);
    }

    private Conversation conversation(ConversationMode mode) {
        return store.conversations.save(Conversation.start(UUID.randomUUID(), USER, null, mode, NOW.minusSeconds(600)));
    }

    @Test
    void anEarlierLookAtTheCvIsLeftOutOnceItIsNoLongerShared() {
        var history = List.of(ChatMessage.user("What is on my CV?"),
                ChatMessage.assistant("", List.of(call("c1", "get_profile", "{}"), call("c2", "application_stats", "{}"))),
                ChatMessage.tool("c1", "Built 15 REST services"), ChatMessage.tool("c2", "3 waiting"));

        assertThat(ChatService.withoutCv(history)).extracting(ChatMessage::content)
                .containsExactly("What is on my CV?", "", "(Left out: the user no longer shares their CV with the AI.)",
                        "3 waiting");
    }

    @Test
    void storesTheTurnRunsTheLoopAndClosesTheRun() {
        Conversation conversation = conversation(ConversationMode.GENERAL);
        llm.then(calls(call("c1", "application_stats", "{}"))).then(text("You have 3 applications waiting."));
        ChatService chat = service();

        ChatService.Turn turn = chat.start(USER, conversation.id(), "  How many applications are waiting?  ", null);
        RunOutcome outcome = chat.run(turn, RunListener.NONE, new Cancellation());

        assertThat(outcome.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(store.messageRows).extracting(Message::role).containsExactly(MessageRole.USER,
                MessageRole.ASSISTANT, MessageRole.TOOL, MessageRole.ASSISTANT);
        assertThat(store.messageRows).allSatisfy(m -> assertThat(m.runId()).isEqualTo(turn.runId()));
        assertThat(store.messageRows.getFirst().content()).isEqualTo("How many applications are waiting?");
        Message toolMessage = store.messageRows.get(2);
        assertThat(toolMessage.toolCallId()).isEqualTo("c1");
        assertThat(toolMessage.content()).startsWith("<tool_result name=\"application_stats\">");
        assertThat(toolMessage.toolResult().result().path("proposed").asInt()).isEqualTo(3);
        assertThat(outcome.messageId()).isEqualTo(store.messageRows.getLast().id());

        AgentRun run = store.runRows.get(turn.runId());
        assertThat(run.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.promptVersion()).isEqualTo(PromptLibrary.AGENT_SYSTEM);
        assertThat(run.model()).isEqualTo("scripted-model");
        assertThat(run.steps()).isEqualTo(3);
        assertThat(run.inputTokens()).isEqualTo(200);
        assertThat(run.finishedAt()).isEqualTo(NOW);
        assertThat(store.steps.findByRun(run.id())).extracting(AgentStep::idx, AgentStep::kind)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(0, StepKind.LLM),
                        org.assertj.core.groups.Tuple.tuple(1, StepKind.TOOL),
                        org.assertj.core.groups.Tuple.tuple(2, StepKind.LLM));

        Conversation updated = store.conversationRows.get(conversation.id());
        assertThat(updated.title()).isEqualTo("How many applications are waiting?");
        assertThat(updated.updatedAt()).isEqualTo(NOW);
        assertThat(llm.requests.getFirst().messages().getFirst().content()).contains("- Cities: Cairo");
    }

    @Test
    void replaysEarlierTurnsAsHistory() {
        Conversation conversation = conversation(ConversationMode.GENERAL);
        llm.then(calls(call("c1", "application_stats", "{}"))).then(text("3 waiting.")).then(text("You're welcome."));
        ChatService chat = service();
        chat.run(chat.start(USER, conversation.id(), "How many?", null), RunListener.NONE, new Cancellation());

        chat.run(chat.start(USER, conversation.id(), "Thanks", null), RunListener.NONE, new Cancellation());

        assertThat(llm.requests.getLast().messages()).extracting(m -> m.role())
                .containsExactly(ChatRole.SYSTEM, ChatRole.USER, ChatRole.ASSISTANT, ChatRole.TOOL, ChatRole.ASSISTANT,
                        ChatRole.USER);
        assertThat(llm.requests.getLast().messages().get(3).toolCallId()).isEqualTo("c1");
    }

    @Test
    void theCvBuilderUsesItsOwnPromptVersion() {
        Conversation conversation = conversation(ConversationMode.CV_BUILDER);
        llm.then(text("What did you study?"));
        ChatService chat = service();

        ChatService.Turn turn = chat.start(USER, conversation.id(), "Help me build my CV", null);
        chat.run(turn, RunListener.NONE, new Cancellation());

        assertThat(store.runRows.get(turn.runId()).promptVersion()).isEqualTo(PromptLibrary.CV_BUILDER);
        assertThat(llm.requests.getFirst().tools()).isEmpty(); // the stats tool is not a CV-builder tool
    }

    @Test
    void anotherUsersConversationIsNotFound() {
        Conversation conversation = conversation(ConversationMode.GENERAL);

        assertThatThrownBy(() -> service().start(UUID.randomUUID(), conversation.id(), "hi", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
    }

    @Test
    void limitsMessagesPerHourAcrossConversations() {
        Conversation a = conversation(ConversationMode.GENERAL);
        Conversation b = conversation(ConversationMode.GENERAL);
        for (int i = 0; i < 3; i++) {
            store.messages.save(Message.user(UUID.randomUUID(), i == 0 ? a.id() : b.id(), null, "m" + i,
                    NOW.minusSeconds(60)));
        }
        store.messages.save(Message.user(UUID.randomUUID(), a.id(), null, "old", NOW.minusSeconds(7200)));

        assertThatThrownBy(() -> service().start(USER, a.id(), "one more", null))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(429);
                    assertThat(e.type().toString()).endsWith("/rate-limited");
                });
    }

    @Test
    void oneRunAtATimePerConversationUnlessTheOldOneIsStale() {
        Conversation conversation = conversation(ConversationMode.GENERAL);
        ChatService chat = service();
        chat.start(USER, conversation.id(), "first", null);

        assertThatThrownBy(() -> chat.start(USER, conversation.id(), "second", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));

        // A run left RUNNING by a crashed instance does not block the conversation for ever.
        Conversation other = conversation(ConversationMode.GENERAL);
        store.runs.save(AgentRun.start(UUID.randomUUID(), other.id(), USER, PromptLibrary.AGENT_SYSTEM,
                NOW.minus(AgentRun.STALE_AFTER).minusSeconds(1)));
        assertThat(chat.start(USER, other.id(), "go", null).runId()).isNotNull();
    }

    @Test
    void aModelFailureClosesTheRunAsFailed() {
        Conversation conversation = conversation(ConversationMode.GENERAL);
        llm.thenFail(new LlmException(503, "no-provider-available", "every provider failed"));
        ChatService chat = service();

        ChatService.Turn turn = chat.start(USER, conversation.id(), "hi", null);
        RunOutcome outcome = chat.run(turn, RunListener.NONE, new Cancellation());

        assertThat(outcome.problemType()).isEqualTo("no-provider-available");
        AgentRun run = store.runRows.get(turn.runId());
        assertThat(run.status()).isEqualTo(RunStatus.FAILED);
        assertThat(run.error()).isEqualTo("every provider failed");
        assertThat(store.messageRows).extracting(Message::role).containsExactly(MessageRole.USER);
    }

    @Test
    void aCancelledRunIsClosedAsCancelled() {
        Conversation conversation = conversation(ConversationMode.GENERAL);
        Cancellation cancellation = new Cancellation();
        llm.then(r -> {
            cancellation.cancel();
            return text("partial answer that nobody reads");
        });
        ChatService chat = service();

        ChatService.Turn turn = chat.start(USER, conversation.id(), "hi", null);
        RunOutcome outcome = chat.run(turn, RunListener.NONE, cancellation);

        assertThat(outcome.status()).isEqualTo(RunStatus.CANCELLED);
        assertThat(store.runRows.get(turn.runId()).status()).isEqualTo(RunStatus.CANCELLED);
    }
}
