package com.jobradar.llmgateway.infra.provider.ollama;

import static com.jobradar.llmgateway.infra.provider.TestProviders.JSON;
import static com.jobradar.llmgateway.infra.provider.TestProviders.conversation;
import static com.jobradar.llmgateway.infra.provider.TestProviders.json;
import static com.jobradar.llmgateway.infra.provider.TestProviders.model;
import static com.jobradar.llmgateway.infra.provider.TestProviders.searchTool;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import com.jobradar.llmgateway.infra.provider.StubServer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class OllamaProviderTest {

    private final StubServer stub = new StubServer();
    private final OllamaProvider provider = new OllamaProvider(new ProviderSettings("ollama", "ollama", stub.baseUrl(), "",
            Map.of(), Map.of(), Duration.ofSeconds(5), List.of(model("ollama", "qwen3", Map.of("think", false)))), JSON);

    @AfterEach
    void stop() {
        stub.close();
    }

    @Test
    void usesNativeChatWithObjectArgumentsFormatAndOptions() {
        stub.fixture("ollama/chat.json");
        JsonNode schema = json("{\"type\":\"object\"}");
        ChatRequest request = new ChatRequest("qwen3", conversation(), List.of(searchTool()), null,
                new ResponseFormat.JsonSchema("x", schema), 0.1, 64);

        ChatResponse response = provider.chat(request);

        StubServer.Recorded sent = stub.lastRequest();
        assertThat(sent.path()).isEqualTo("/api/chat");
        assertThat(sent.header("Authorization")).isNull();
        JsonNode body = sent.json();
        assertThat(body.path("stream").asBoolean(true)).isFalse();
        assertThat(body.path("think").asBoolean(true)).isFalse();
        assertThat(body.path("format")).isEqualTo(schema);
        assertThat(body.path("options").path("num_predict").asInt()).isEqualTo(64);
        assertThat(body.path("messages").get(2).path("tool_calls").get(0).path("function").path("arguments")
                .path("query").asString()).isEqualTo("java");
        assertThat(body.path("messages").get(3).path("tool_name").asString()).isEqualTo("search_postings");

        assertThat(response.message().toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("call_0");
            assertThat(call.arguments().path("query").asString()).isEqualTo("java");
        });
        assertThat(response.finishReason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(response.usage().inputTokens()).isEqualTo(64);
        assertThat(response.usage().outputTokens()).isEqualTo(18);
    }

    @Test
    void streamsNewlineDelimitedJson() {
        stub.fixture("ollama/stream.ndjson");
        List<ChatChunk> chunks;
        try (Stream<ChatChunk> stream = provider.stream(ChatRequest.of(List.of(ChatMessage.user("hi"))).withModel("qwen3"))) {
            chunks = stream.toList();
        }

        assertThat(stub.lastRequest().json().path("stream").asBoolean()).isTrue();
        assertThat(chunks).filteredOn(ChatChunk.Token.class::isInstance)
                .extracting(c -> ((ChatChunk.Token) c).text()).containsExactly("Hel", "lo");
        ChatChunk.Finished finished = (ChatChunk.Finished) chunks.getLast();
        assertThat(finished.usage().inputTokens()).isEqualTo(12);
        assertThat(finished.usage().outputTokens()).isEqualTo(2);
    }

    @Test
    void embedsThroughApiEmbed() {
        stub.fixture("ollama/embed.json");

        var response = provider.embed(new EmbeddingRequest("nomic-embed-text", List.of("a", "b"), null));

        assertThat(stub.lastRequest().path()).isEqualTo("/api/embed");
        assertThat(response.vectors()).hasSize(2);
        assertThat(response.usage().inputTokens()).isEqualTo(6);
    }
}
