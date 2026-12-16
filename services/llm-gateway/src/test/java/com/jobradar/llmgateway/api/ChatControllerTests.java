package com.jobradar.llmgateway.api;

import static com.jobradar.llmgateway.api.SliceSupport.service;
import static com.jobradar.llmgateway.api.SliceSupport.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.llmgateway.application.ChatCommand;
import com.jobradar.llmgateway.application.ChatResult;
import com.jobradar.llmgateway.application.ChatService;
import com.jobradar.llmgateway.application.ChatStreamListener;
import com.jobradar.llmgateway.application.LlmGatewayException;
import com.jobradar.llmgateway.config.SecurityConfig;
import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.Role;
import com.jobradar.llmgateway.domain.ToolCall;
import com.jobradar.llmgateway.domain.ToolChoice;
import com.jobradar.llmgateway.domain.Usage;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.node.JsonNodeFactory;

@WebMvcTest(ChatController.class)
@Import({SecurityConfig.class, SliceSupport.StreamExecutor.class})
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class ChatControllerTests {

    private static final String BODY = """
            {"profile":"smart","purpose":"agent","userId":"0193e0a0-0000-7000-8000-000000000042",
             "messages":[{"role":"system","content":"Be brief."},{"role":"user","content":"Find java jobs"}],
             "tools":[{"name":"search_postings","description":"Search","parameters":{"type":"object"}}],
             "toolChoice":{"name":"search_postings"},"temperature":0.2,"maxTokens":300}
            """;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ChatService chat;

    private static ChatResult result() {
        return new ChatResult("id-1", "groq", "llama", ChatMessage.assistant("Here you go"), FinishReason.STOP,
                new Usage(10, 4, new java.math.BigDecimal("0.000123")),
                List.of(new Attempt("nvidia", "gpt-oss-120b", Attempt.Outcome.RATE_LIMITED, "http_429", 12),
                        new Attempt("groq", "llama", Attempt.Outcome.OK, null, 80)), false);
    }

    @Test
    void requiresAToken() throws Exception {
        mvc.perform(post("/v1/chat").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refusesUserTokensWithoutTheInternalScope() throws Exception {
        mvc.perform(post("/v1/chat").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        then(chat).should(never()).chat(any());
    }

    @Test
    void mapsTheBodyAndReturnsTheAnswerWithAttempts() throws Exception {
        given(chat.chat(any())).willReturn(result());

        mvc.perform(post("/v1/chat").with(service()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("groq"))
                .andExpect(jsonPath("$.message.role").value("assistant"))
                .andExpect(jsonPath("$.message.content").value("Here you go"))
                .andExpect(jsonPath("$.finishReason").value("stop"))
                .andExpect(jsonPath("$.usage.inputTokens").value(10))
                .andExpect(jsonPath("$.attempts[0].outcome").value("rate_limited"))
                .andExpect(jsonPath("$.attempts[1].provider").value("groq"));

        ArgumentCaptor<ChatCommand> command = ArgumentCaptor.forClass(ChatCommand.class);
        then(chat).should().chat(command.capture());
        assertThat(command.getValue().profile()).isEqualTo("smart");
        assertThat(command.getValue().purpose()).isEqualTo("agent");
        assertThat(command.getValue().userId()).isEqualTo(SliceSupport.USER_ID);
        assertThat(command.getValue().request().messages()).extracting(ChatMessage::role)
                .containsExactly(Role.SYSTEM, Role.USER);
        assertThat(command.getValue().request().toolChoice()).isEqualTo(ToolChoice.tool("search_postings"));
        assertThat(command.getValue().request().maxTokens()).isEqualTo(300);
    }

    @Test
    void defaultsTheProfileToFast() throws Exception {
        given(chat.chat(any())).willReturn(result());

        mvc.perform(post("/v1/chat").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}"))
                .andExpect(status().isOk());

        ArgumentCaptor<ChatCommand> command = ArgumentCaptor.forClass(ChatCommand.class);
        then(chat).should().chat(command.capture());
        assertThat(command.getValue().profile()).isEqualTo("fast");
    }

    @Test
    void validatesTheBody() throws Exception {
        mvc.perform(post("/v1/chat").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messages\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/v1/chat").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}],\"temperature\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/v1/chat").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}],\"toolChoice\":\"sometimes\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("toolChoice")));
        then(chat).should(never()).chat(any());
    }

    @Test
    void routingFailuresBecomeProblemsWithAttempts() throws Exception {
        given(chat.chat(any())).willThrow(LlmGatewayException.budgetExhausted(
                List.of(new Attempt("anthropic", "claude-sonnet-4-5", Attempt.Outcome.SKIPPED, "budget", 0))));

        mvc.perform(post("/v1/chat").with(service()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("/budget-exhausted")))
                .andExpect(jsonPath("$.attempts[0].reason").value("budget"));
    }

    @Test
    void streamsServerSentEvents() throws Exception {
        doAnswer(inv -> {
            ChatStreamListener listener = inv.getArgument(1);
            listener.token("Hel");
            listener.token("lo");
            listener.toolCall(new ToolCall("call_1", "search_postings",
                    JsonNodeFactory.instance.objectNode().put("query", "java")));
            listener.done(result());
            return null;
        }).when(chat).stream(any(), any());

        MvcResult started = mvc.perform(post("/v1/chat/stream").with(service())
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM).content(BODY))
                .andExpect(status().isOk())
                .andReturn();
        String events = started.getResponse().getContentAsString();

        assertThat(events).contains("event:token\ndata: {\"text\":\"Hel\"}", "event:token\ndata: {\"text\":\"lo\"}",
                "event:tool_call\ndata: {\"id\":\"call_1\",\"name\":\"search_postings\",\"arguments\":{\"query\":\"java\"}}",
                "event:done\ndata: {\"id\":\"id-1\"");
    }

    @Test
    void streamFailuresBecomeErrorEvents() throws Exception {
        doAnswer(inv -> {
            ChatStreamListener listener = inv.getArgument(1);
            listener.error(LlmGatewayException.noProviderAvailable(List.of()));
            return null;
        }).when(chat).stream(any(), any());

        String events = mvc.perform(post("/v1/chat/stream").with(service())
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM).content(BODY))
                .andReturn().getResponse().getContentAsString();

        assertThat(events).contains("event:error").contains("\"status\":503").contains("no-provider-available");
    }
}
