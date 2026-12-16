package com.jobradar.agent.api;

import static com.jobradar.agent.api.SliceSupport.NOW;
import static com.jobradar.agent.api.SliceSupport.PROBLEMS;
import static com.jobradar.agent.api.SliceSupport.USER;
import static com.jobradar.agent.api.SliceSupport.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.agent.application.ChatService;
import com.jobradar.agent.application.ConversationService;
import com.jobradar.agent.application.agent.RunListener;
import com.jobradar.agent.application.agent.RunOutcome;
import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.tool.ToolOutcome;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.application.view.ConversationDetailView;
import com.jobradar.agent.application.view.ConversationView;
import com.jobradar.agent.application.view.MessageView;
import com.jobradar.agent.application.view.RunView;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.RunStatus;
import com.jobradar.agent.domain.RunTotals;
import com.jobradar.agent.domain.chat.ToolCall;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(ConversationController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
@Import(SliceSupport.AgentBeans.class)
class ConversationControllerTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID CONVERSATION = UUID.fromString("0193e0a0-0000-7000-8000-0000000000c1");
    private static final UUID RUN = UUID.fromString("0193e0a0-0000-7000-8000-0000000000e1");
    private static final UUID ANSWER = UUID.fromString("0193e0a0-0000-7000-8000-0000000000f1");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ConversationService conversations;

    @MockitoBean
    ChatService chat;

    private static ConversationView view() {
        return new ConversationView(CONVERSATION, "New conversation", "GENERAL", NOW, NOW);
    }

    private static ChatService.Turn turn() {
        return new ChatService.Turn(USER, CONVERSATION, RUN, ConversationMode.GENERAL, "hot backend jobs?", null,
                List.of());
    }

    /** The SSE body as (event, data) pairs. */
    private static List<Map.Entry<String, JsonNode>> events(MvcResult result) throws Exception {
        List<Map.Entry<String, JsonNode>> events = new ArrayList<>();
        String event = null;
        for (String line : result.getResponse().getContentAsString().split("\n")) {
            if (line.startsWith("event:")) {
                event = line.substring(6).strip();
            } else if (line.startsWith("data:")) {
                events.add(Map.entry(event, JSON.readTree(line.substring(5).strip())));
            }
        }
        return events;
    }

    private MvcResult stream(String body) throws Exception {
        MvcResult started = mvc.perform(post("/conversations/" + CONVERSATION + "/messages").with(user())
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM).content(body))
                .andExpect(request().asyncStarted())
                .andReturn();
        started.getAsyncResult(5_000);
        return started;
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/conversations")).andExpect(status().isUnauthorized());
        mvc.perform(post("/conversations/" + CONVERSATION + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\": \"hi\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void createsAConversationWithOrWithoutABody() throws Exception {
        given(conversations.create(eq(USER), any(), any())).willReturn(view());

        mvc.perform(post("/conversations").with(user()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(CONVERSATION.toString()))
                .andExpect(jsonPath("$.mode").value("GENERAL"));
        mvc.perform(post("/conversations").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"CV\", \"mode\": \"CV_BUILDER\"}"))
                .andExpect(status().isCreated());

        then(conversations).should().create(USER, null, null);
        then(conversations).should().create(USER, "CV", "CV_BUILDER");
    }

    @Test
    void rejectsAnOverlongTitle() throws Exception {
        mvc.perform(post("/conversations").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"" + "t".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "validation-failed"));
    }

    @Test
    void listsWithACursor() throws Exception {
        given(conversations.list(USER, "abc", 5)).willReturn(CursorPage.of(List.of(view()), "next"));

        mvc.perform(get("/conversations").param("cursor", "abc").param("limit", "5").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].title").value("New conversation"))
                .andExpect(jsonPath("$.nextCursor").value("next"));
    }

    @Test
    void readsAConversationWithFoldedToolResults() throws Exception {
        MessageView answer = new MessageView(ANSWER, "assistant", "Two postings.",
                List.of(new MessageView.ToolCallView("c1", "search_postings", JSON.readTree("{\"query\":\"java\"}"))),
                List.of(new MessageView.ToolResultView("c1", "search_postings", true, "2 postings",
                        JSON.readTree("{\"items\": []}"))),
                RUN, NOW);
        given(conversations.get(USER, CONVERSATION)).willReturn(new ConversationDetailView(CONVERSATION, "Jobs",
                "GENERAL", NOW, NOW, List.of(answer)));

        mvc.perform(get("/conversations/" + CONVERSATION).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].role").value("assistant"))
                .andExpect(jsonPath("$.messages[0].toolCalls[0].arguments.query").value("java"))
                .andExpect(jsonPath("$.messages[0].toolResults[0].result.items").isArray())
                .andExpect(jsonPath("$.messages[0].toolResults[0].summary").value("2 postings"));
    }

    @Test
    void anUnknownConversationIsAProblem() throws Exception {
        given(conversations.get(USER, CONVERSATION)).willThrow(ApiException.notFound("Conversation", CONVERSATION));

        mvc.perform(get("/conversations/" + CONVERSATION).with(user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
    }

    @Test
    void deletes() throws Exception {
        mvc.perform(delete("/conversations/" + CONVERSATION).with(user())).andExpect(status().isNoContent());

        then(conversations).should().delete(USER, CONVERSATION);
    }

    @Test
    void readsARunTrace() throws Exception {
        given(conversations.run(USER, CONVERSATION, RUN)).willReturn(new RunView(RUN, CONVERSATION,
                "agent-system.v1", "groq", "llama-3.3-70b", "COMPLETED", 3, 900, 60, new BigDecimal("0.0004"), null,
                NOW, NOW, List.of(new RunView.StepView(0, "LLM", "llm", null, null, 800, null, NOW))));

        mvc.perform(get("/conversations/" + CONVERSATION + "/runs/" + RUN).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.promptVersion").value("agent-system.v1"))
                .andExpect(jsonPath("$.costUsd").value(0.0004))
                .andExpect(jsonPath("$.trace[0].kind").value("LLM"));
    }

    @Test
    void streamsTokensToolCardsAndDone() throws Exception {
        given(chat.start(USER, CONVERSATION, "hot backend jobs?", null)).willReturn(turn());
        AtomicReference<String> runAs = new AtomicReference<>();
        given(chat.run(any(), any(), any())).willAnswer(invocation -> {
            runAs.set(SecurityContextHolder.getContext().getAuthentication().getName());
            RunListener listener = invocation.getArgument(1);
            ToolCall call = new ToolCall("c1", "search_postings", JSON.readTree("{\"query\": \"backend\"}"));
            listener.toolCall(call);
            listener.toolResult(new ToolOutcome(call, ToolResult.ok("1 posting",
                    JSON.readTree("{\"items\": [{\"postingId\": \"p1\", \"title\": \"Backend Engineer\"}]}")), 12, null));
            listener.token("Found ");
            listener.token("one.");
            return new RunOutcome(RunStatus.COMPLETED, "Found one.", ANSWER,
                    new RunTotals(3, 2, 900, 60, new BigDecimal("0.0004"), "groq", "llama"), null, null);
        });

        List<Map.Entry<String, JsonNode>> events = events(stream("{\"content\": \"hot backend jobs?\"}"));

        assertThat(events).extracting(Map.Entry::getKey)
                .containsExactly("tool_call", "tool_result", "token", "token", "done");
        assertThat(events.get(0).getValue().path("arguments").path("query").asString()).isEqualTo("backend");
        JsonNode result = events.get(1).getValue();
        assertThat(result.path("id").asString()).isEqualTo("c1");
        assertThat(result.path("ok").asBoolean()).isTrue();
        assertThat(result.path("summary").asString()).isEqualTo("1 posting");
        assertThat(result.path("result").path("items").get(0).path("postingId").asString()).isEqualTo("p1");
        assertThat(events.get(2).getValue().path("text").asString()).isEqualTo("Found ");
        JsonNode done = events.get(4).getValue();
        assertThat(done.path("messageId").asString()).isEqualTo(ANSWER.toString());
        assertThat(done.path("runId").asString()).isEqualTo(RUN.toString());
        assertThat(done.path("status").asString()).isEqualTo("COMPLETED");
        assertThat(done.path("usage").path("inputTokens").asInt()).isEqualTo(900);
        // The run thread acts as the signed-in user, so tools call other services with the user's token.
        assertThat(runAs.get()).isEqualTo(USER.toString());
    }

    @Test
    void passesThePostingTheUserHasOpen() throws Exception {
        UUID posting = UUID.randomUUID();
        given(chat.start(USER, CONVERSATION, "Tailor my CV for this", posting)).willReturn(turn());
        given(chat.run(any(), any(), any())).willReturn(new RunOutcome(RunStatus.COMPLETED, "ok", ANSWER,
                RunTotals.ZERO, null, null));

        stream("{\"content\": \"Tailor my CV for this\", \"context\": {\"postingId\": \"" + posting + "\"}}");

        then(chat).should().start(USER, CONVERSATION, "Tailor my CV for this", posting);
    }

    @Test
    void aFailedRunEndsWithAnErrorEventShapedAsAProblem() throws Exception {
        given(chat.start(any(), any(), any(), isNull())).willReturn(turn());
        given(chat.run(any(), any(), any())).willReturn(RunOutcome.failed(RunTotals.ZERO, "monthly budget spent",
                "budget-exhausted"));

        List<Map.Entry<String, JsonNode>> events = events(stream("{\"content\": \"hot backend jobs?\"}"));

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.getKey()).isEqualTo("error");
            assertThat(e.getValue().path("type").asString()).isEqualTo(PROBLEMS + "budget-exhausted");
            assertThat(e.getValue().path("status").asInt()).isEqualTo(429);
            assertThat(e.getValue().path("title").asString()).isNotBlank();
            assertThat(e.getValue().path("detail").asString()).isEqualTo("monthly budget spent");
            assertThat(e.getValue().path("runId").asString()).isEqualTo(RUN.toString());
        });
    }

    @Test
    void checksTheTurnBeforeTheStreamOpens() throws Exception {
        given(chat.start(USER, CONVERSATION, "again", null)).willThrow(new ApiException(HttpStatus.CONFLICT,
                "run-in-progress", "The copilot is still answering", "wait"));

        mvc.perform(post("/conversations/" + CONVERSATION + "/messages").with(user())
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM)
                        .content("{\"content\": \"again\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "run-in-progress"));
        then(chat).should(never()).run(any(), any(), any());
    }

    @Test
    void rejectsAnEmptyOrOverlongMessage() throws Exception {
        for (String content : List.of("\"\"", "\"   \"", "\"" + "x".repeat(4001) + "\"")) {
            mvc.perform(post("/conversations/" + CONVERSATION + "/messages").with(user())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"content\": " + content + "}"))
                    .andExpect(status().isBadRequest());
        }
        then(chat).should(never()).start(any(), any(), any(), any());
    }

    @Test
    void aClientThatLeavesCancelsTheRun() throws Exception {
        given(chat.start(any(), any(), any(), isNull())).willReturn(turn());
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch cancelled = new CountDownLatch(1);
        given(chat.run(any(), any(), any())).willAnswer(invocation -> {
            Cancellation cancellation = invocation.getArgument(2);
            try (Cancellation.Registration ignored = cancellation.onCancel(cancelled::countDown)) {
                running.countDown();
                cancelled.await(5, TimeUnit.SECONDS); // a model that would otherwise keep going
            }
            return new RunOutcome(RunStatus.CANCELLED, null, null, RunTotals.ZERO, null, null);
        });

        MvcResult started = mvc.perform(post("/conversations/" + CONVERSATION + "/messages").with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\": \"hi\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();
        assertThat(running.await(2, TimeUnit.SECONDS)).isTrue();
        // The container reports the broken connection to the async listeners, as Tomcat does on a disconnect.
        MockAsyncContext async = (MockAsyncContext) started.getRequest().getAsyncContext();
        for (AsyncListener listener : async.getListeners()) {
            listener.onError(new AsyncEvent(async, new IOException("Broken pipe")));
        }

        assertThat(cancelled.await(2, TimeUnit.SECONDS)).isTrue();
    }
}
