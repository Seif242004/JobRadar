package com.jobradar.llmgateway.infra.provider.cohere;

import static com.jobradar.llmgateway.infra.provider.TestProviders.JSON;
import static com.jobradar.llmgateway.infra.provider.TestProviders.conversation;
import static com.jobradar.llmgateway.infra.provider.TestProviders.json;
import static com.jobradar.llmgateway.infra.provider.TestProviders.model;
import static com.jobradar.llmgateway.infra.provider.TestProviders.searchTool;
import static com.jobradar.llmgateway.infra.provider.TestProviders.settings;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.infra.provider.StubServer;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class CohereProviderTest {

    private final StubServer stub = new StubServer();
    private final CohereProvider provider = new CohereProvider(
            settings("cohere", "cohere", stub.baseUrl(), Map.of(), model("cohere", "command-r-08-2024", Map.of())), JSON);

    @AfterEach
    void stop() {
        stub.close();
    }

    @Test
    void translatesChatV2AndParsesToolCalls() {
        stub.fixture("cohere/chat-tool-call.json");
        ChatRequest request = new ChatRequest("command-r-08-2024", conversation(), List.of(searchTool()), null,
                new ResponseFormat.JsonSchema("answer", json("{\"type\":\"object\"}")), 0.2, 100);

        ChatResponse response = provider.chat(request);

        StubServer.Recorded sent = stub.lastRequest();
        assertThat(sent.path()).isEqualTo("/v2/chat");
        assertThat(sent.header("Authorization")).isEqualTo("Bearer test-key");
        JsonNode body = sent.json();
        assertThat(body.path("messages").get(0).path("role").asString()).isEqualTo("system");
        assertThat(body.path("messages").get(2).path("tool_calls").get(0).path("function").path("arguments").asString())
                .isEqualTo("{\"query\":\"java\"}");
        assertThat(body.path("messages").get(3).path("tool_call_id").asString()).isEqualTo("call_9");
        assertThat(body.path("tools").get(0).path("type").asString()).isEqualTo("function");
        assertThat(body.path("response_format").path("type").asString()).isEqualTo("json_object");
        assertThat(body.path("response_format").path("json_schema").path("type").asString()).isEqualTo("object");

        assertThat(response.message().toolCalls()).singleElement()
                .satisfies(call -> assertThat(call.arguments().path("query").asString()).isEqualTo("java"));
        assertThat(response.finishReason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(response.usage().inputTokens()).isEqualTo(700);
    }

    @Test
    void streamsTypedEvents() {
        stub.fixture("cohere/stream.sse");
        List<ChatChunk> chunks;
        try (Stream<ChatChunk> stream = provider.stream(new ChatRequest("command-r-08-2024", conversation(),
                List.of(searchTool()), null, null, null, null))) {
            chunks = stream.toList();
        }

        assertThat(chunks).filteredOn(ChatChunk.Token.class::isInstance)
                .extracting(c -> ((ChatChunk.Token) c).text()).containsExactly("Sure", ", searching.");
        assertThat(chunks).filteredOn(ChatChunk.ToolCallReady.class::isInstance).singleElement()
                .satisfies(c -> assertThat(((ChatChunk.ToolCallReady) c).call().arguments().path("query").asString())
                        .isEqualTo("java"));
        ChatChunk.Finished finished = (ChatChunk.Finished) chunks.getLast();
        assertThat(finished.reason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(finished.usage().outputTokens()).isEqualTo(20);
    }

    @Test
    void embedsWithEmbedV2() {
        stub.fixture("cohere/embed.json");

        EmbeddingResponse response = provider.embed(new EmbeddingRequest("embed-v4.0", List.of("a", "b"), 1024));

        JsonNode body = stub.lastRequest().json();
        assertThat(stub.lastRequest().path()).isEqualTo("/v2/embed");
        assertThat(body.path("input_type").asString()).isEqualTo("search_document");
        assertThat(body.path("embedding_types").get(0).asString()).isEqualTo("float");
        assertThat(body.path("output_dimension").asInt()).isEqualTo(1024);
        assertThat(response.vectors().get(1)).containsExactly(0.3f, 0.4f);
        assertThat(response.usage().inputTokens()).isEqualTo(4);
    }
}
