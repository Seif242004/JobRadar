package com.jobradar.llmgateway.infra.provider.anthropic;

import static com.jobradar.llmgateway.infra.provider.TestProviders.JSON;
import static com.jobradar.llmgateway.infra.provider.TestProviders.conversation;
import static com.jobradar.llmgateway.infra.provider.TestProviders.json;
import static com.jobradar.llmgateway.infra.provider.TestProviders.model;
import static com.jobradar.llmgateway.infra.provider.TestProviders.searchTool;
import static com.jobradar.llmgateway.infra.provider.TestProviders.settings;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.ToolChoice;
import com.jobradar.llmgateway.infra.provider.StubServer;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class AnthropicProviderTest {

    private final StubServer stub = new StubServer();
    private final AnthropicProvider provider = new AnthropicProvider(
            settings("anthropic", "anthropic", stub.baseUrl(), Map.of(), model("anthropic", "claude-sonnet-4-5", Map.of())),
            JSON);

    @AfterEach
    void stop() {
        stub.close();
    }

    @Test
    void splitsSystemPromptAndUsesToolUseAndToolResultBlocks() {
        stub.fixture("anthropic/message-tool-use.json");
        ChatRequest request = new ChatRequest("claude-sonnet-4-5", conversation(), List.of(searchTool()),
                new ToolChoice(ToolChoice.Mode.REQUIRED, null), null, 1.5, null);

        ChatResponse response = provider.chat(request);

        StubServer.Recorded sent = stub.lastRequest();
        assertThat(sent.path()).isEqualTo("/v1/messages");
        assertThat(sent.header("x-api-key")).isEqualTo("test-key");
        assertThat(sent.header("anthropic-version")).isEqualTo("2023-06-01");
        JsonNode body = sent.json();
        assertThat(body.path("system").asString()).isEqualTo("You are JobRadar's copilot.");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(4096);
        assertThat(body.path("temperature").asDouble()).isEqualTo(1.0);
        JsonNode messages = body.path("messages");
        // user, assistant(tool_use), user(tool_result + follow-up text merged into one turn)
        assertThat(messages).hasSize(3);
        assertThat(messages.get(1).path("content").get(0).path("type").asString()).isEqualTo("tool_use");
        assertThat(messages.get(1).path("content").get(0).path("input").path("query").asString()).isEqualTo("java");
        JsonNode lastTurn = messages.get(2);
        assertThat(lastTurn.path("role").asString()).isEqualTo("user");
        assertThat(lastTurn.path("content").get(0).path("type").asString()).isEqualTo("tool_result");
        assertThat(lastTurn.path("content").get(0).path("tool_use_id").asString()).isEqualTo("call_9");
        assertThat(lastTurn.path("content").get(1).path("text").asString()).isEqualTo("Thanks, which is best?");
        assertThat(body.path("tools").get(0).path("input_schema").path("type").asString()).isEqualTo("object");
        assertThat(body.path("tool_choice").path("type").asString()).isEqualTo("any");

        assertThat(response.message().content()).isEqualTo("I'll look that up.");
        assertThat(response.message().toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("toolu_01");
            assertThat(call.arguments().path("limit").asInt()).isEqualTo(5);
        });
        assertThat(response.finishReason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(response.usage().inputTokens()).isEqualTo(310);
        assertThat(response.usage().outputTokens()).isEqualTo(48);
    }

    @Test
    void obtainsJsonByForcingASingleTool() {
        stub.fixture("anthropic/message-forced-json.json");
        JsonNode schema = json("{\"type\":\"object\",\"properties\":{\"fit\":{\"type\":\"integer\"}}}");
        ChatRequest request = new ChatRequest("claude-sonnet-4-5", List.of(ChatMessage.user("rate this")), null, null,
                new ResponseFormat.JsonSchema("fit", schema), 0.0, 300);

        ChatResponse response = provider.chat(request);

        JsonNode body = stub.lastRequest().json();
        assertThat(body.path("tools")).hasSize(1);
        assertThat(body.path("tools").get(0).path("name").asString()).isEqualTo(AnthropicProvider.JSON_TOOL);
        assertThat(body.path("tools").get(0).path("input_schema")).isEqualTo(schema);
        assertThat(body.path("tool_choice").path("name").asString()).isEqualTo(AnthropicProvider.JSON_TOOL);
        assertThat(JSON.readTree(response.message().content()).path("fit").asInt()).isEqualTo(82);
        assertThat(response.message().toolCalls()).isEmpty();
        assertThat(response.finishReason()).isEqualTo(FinishReason.STOP);
    }

    @Test
    void streamsTextAndToolUseFromMessageEvents() {
        stub.fixture("anthropic/stream.sse");
        List<ChatChunk> chunks;
        try (Stream<ChatChunk> stream = provider.stream(new ChatRequest("claude-sonnet-4-5", conversation(),
                List.of(searchTool()), null, null, null, null))) {
            chunks = stream.toList();
        }

        assertThat(stub.lastRequest().json().path("stream").asBoolean()).isTrue();
        assertThat(chunks).filteredOn(ChatChunk.Token.class::isInstance)
                .extracting(c -> ((ChatChunk.Token) c).text()).containsExactly("Checking ", "now.");
        assertThat(chunks).filteredOn(ChatChunk.ToolCallReady.class::isInstance).singleElement().satisfies(c -> {
            var call = ((ChatChunk.ToolCallReady) c).call();
            assertThat(call.id()).isEqualTo("toolu_s1");
            assertThat(call.arguments().path("query").asString()).isEqualTo("java");
        });
        ChatChunk.Finished finished = (ChatChunk.Finished) chunks.getLast();
        assertThat(finished.reason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(finished.usage().inputTokens()).isEqualTo(95);
        assertThat(finished.usage().outputTokens()).isEqualTo(42);
    }
}
