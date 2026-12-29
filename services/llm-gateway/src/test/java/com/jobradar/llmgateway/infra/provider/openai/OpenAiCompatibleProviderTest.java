package com.jobradar.llmgateway.infra.provider.openai;

import static com.jobradar.llmgateway.infra.provider.TestProviders.JSON;
import static com.jobradar.llmgateway.infra.provider.TestProviders.conversation;
import static com.jobradar.llmgateway.infra.provider.TestProviders.json;
import static com.jobradar.llmgateway.infra.provider.TestProviders.model;
import static com.jobradar.llmgateway.infra.provider.TestProviders.searchTool;
import static com.jobradar.llmgateway.infra.provider.TestProviders.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.ToolChoice;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import com.jobradar.llmgateway.infra.provider.StubServer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class OpenAiCompatibleProviderTest {

    private final StubServer stub = new StubServer();

    @AfterEach
    void stop() {
        stub.close();
    }

    private OpenAiCompatibleProvider provider(Map<String, String> options) {
        return new OpenAiCompatibleProvider(settings("groq", "openai", stub.baseUrl() + "/v1", options,
                model("groq", "llama-3.3-70b-versatile", Map.of("chat_template_kwargs", Map.of("enable_thinking", false)))),
                JSON);
    }

    @Test
    void translatesConversationToolsAndSchemaAndParsesToolCalls() {
        stub.fixture("openai/chat-tool-calls.json");
        ChatRequest request = new ChatRequest("llama-3.3-70b-versatile", conversation(), List.of(searchTool()),
                ToolChoice.tool("search_postings"), null, 0.2, 512);

        ChatResponse response = provider(Map.of()).chat(request);

        StubServer.Recorded sent = stub.lastRequest();
        assertThat(sent.path()).isEqualTo("/v1/chat/completions");
        assertThat(sent.header("Authorization")).isEqualTo("Bearer test-key");
        assertThat(sent.header("X-Extra")).isEqualTo("1");
        JsonNode body = sent.json();
        assertThat(body.path("model").asString()).isEqualTo("llama-3.3-70b-versatile");
        assertThat(body.path("messages")).hasSize(5);
        assertThat(body.path("messages").get(0).path("role").asString()).isEqualTo("system");
        JsonNode assistant = body.path("messages").get(2);
        assertThat(assistant.path("content").isNull()).isTrue();
        assertThat(assistant.path("tool_calls").get(0).path("function").path("arguments").asString())
                .isEqualTo("{\"query\":\"java\"}");
        assertThat(body.path("messages").get(3).path("tool_call_id").asString()).isEqualTo("call_9");
        assertThat(body.path("tools").get(0).path("function").path("name").asString()).isEqualTo("search_postings");
        assertThat(body.path("tool_choice").path("function").path("name").asString()).isEqualTo("search_postings");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(512);
        assertThat(body.path("chat_template_kwargs").path("enable_thinking").asBoolean(true)).isFalse();

        assertThat(response.finishReason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(response.message().toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("call_search_1");
            assertThat(call.name()).isEqualTo("search_postings");
            assertThat(call.arguments().path("limit").asInt()).isEqualTo(5);
        });
        assertThat(response.usage().inputTokens()).isEqualTo(182);
        assertThat(response.usage().outputTokens()).isEqualTo(27);
    }

    @Test
    void sendsJsonSchemaResponseFormat() {
        stub.fixture("openai/chat-text.json");
        JsonNode schema = json("{\"type\":\"object\",\"properties\":{\"fit\":{\"type\":\"integer\"}}}");
        ChatRequest request = new ChatRequest("llama-3.3-70b-versatile", List.of(ChatMessage.user("rate")), null, null,
                new ResponseFormat.JsonSchema("fit", schema), 0.0, null);

        ChatResponse response = provider(Map.of()).chat(request);

        JsonNode format = stub.lastRequest().json().path("response_format");
        assertThat(format.path("type").asString()).isEqualTo("json_schema");
        assertThat(format.path("json_schema").path("name").asString()).isEqualTo("fit");
        assertThat(format.path("json_schema").path("schema")).isEqualTo(schema);
        assertThat(response.message().content()).isEqualTo("{\"fit\": 82}");
        assertThat(response.finishReason()).isEqualTo(FinishReason.STOP);
    }

    @Test
    void jsonObjectModePutsTheSchemaInASystemMessage() {
        stub.fixture("openai/chat-text.json");
        ChatRequest request = new ChatRequest("m", List.of(ChatMessage.user("rate")), null, null,
                new ResponseFormat.JsonSchema("fit", json("{\"type\":\"object\"}")), null, null);

        provider(Map.of("json-mode", "json_object")).chat(request);

        JsonNode body = stub.lastRequest().json();
        assertThat(body.path("response_format").path("type").asString()).isEqualTo("json_object");
        assertThat(body.path("messages").get(0).path("content").asString()).contains("JSON Schema");
    }

    @Test
    void azureUsesDeploymentPathApiKeyHeaderAndApiVersion() {
        stub.fixture("openai/chat-text.json");
        OpenAiCompatibleProvider azure = new OpenAiCompatibleProvider(settings("azure-openai", "openai",
                stub.baseUrl() + "/openai/deployments", Map.of("auth", "api-key", "deployment-path", "true",
                        "api-version", "2024-10-21"), model("azure-openai", "my-gpt", Map.of())), JSON);

        azure.chat(ChatRequest.of(List.of(ChatMessage.user("hi"))).withModel("my-gpt"));

        StubServer.Recorded sent = stub.lastRequest();
        assertThat(sent.path()).isEqualTo("/openai/deployments/my-gpt/chat/completions");
        assertThat(sent.query()).isEqualTo("api-version=2024-10-21");
        assertThat(sent.header("api-key")).isEqualTo("test-key");
        assertThat(sent.header("Authorization")).isNull();
    }

    @Test
    void streamsTokensAndReassemblesToolCallDeltas() {
        stub.fixture("openai/stream-tool-calls.sse");
        List<ChatChunk> chunks;
        try (Stream<ChatChunk> stream = provider(Map.of()).stream(
                new ChatRequest("llama-3.3-70b-versatile", conversation(), List.of(searchTool()), null, null, null, null))) {
            chunks = stream.toList();
        }

        assertThat(stub.lastRequest().json().path("stream").asBoolean()).isTrue();
        assertThat(stub.lastRequest().json().path("stream_options").path("include_usage").asBoolean()).isTrue();
        assertThat(chunks).filteredOn(ChatChunk.Token.class::isInstance)
                .extracting(c -> ((ChatChunk.Token) c).text()).containsExactly("Let me ", "search.");
        List<ChatChunk.ToolCallReady> calls = chunks.stream().filter(ChatChunk.ToolCallReady.class::isInstance)
                .map(ChatChunk.ToolCallReady.class::cast).toList();
        assertThat(calls).hasSize(2);
        assertThat(calls.get(0).call().id()).isEqualTo("call_1");
        assertThat(calls.get(0).call().arguments().path("query").asString()).isEqualTo("java");
        assertThat(calls.get(1).call().name()).isEqualTo("explain_match");
        ChatChunk.Finished finished = (ChatChunk.Finished) chunks.getLast();
        assertThat(finished.reason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(finished.usage().inputTokens()).isEqualTo(120);
        assertThat(finished.usage().outputTokens()).isEqualTo(31);
    }

    @Test
    void embedsWithDimensionsAndRestoresInputOrder() {
        stub.fixture("openai/embeddings.json");

        EmbeddingResponse response = provider(Map.of()).embed(new EmbeddingRequest("text-embedding-3-small",
                List.of("first", "second"), 1024));

        JsonNode body = stub.lastRequest().json();
        assertThat(stub.lastRequest().path()).isEqualTo("/v1/embeddings");
        assertThat(body.path("dimensions").asInt()).isEqualTo(1024);
        assertThat(body.path("input")).hasSize(2);
        assertThat(response.vectors().get(0)).containsExactly(0.6f, 0.8f, 0.0f);
        assertThat(response.vectors().get(1)).containsExactly(0.0f, 1.0f, 0.0f);
        assertThat(response.usage().inputTokens()).isEqualTo(9);
    }

    @Test
    void neverReturnsTheModelsThinking() {
        stub.json(200, """
                {"id": "c1", "model": "m", "choices": [{"finish_reason": "stop", "message": {"role": "assistant",
                 "reasoning_content": "The person seems junior", "content": "<think>Let me see {x}</think>\\n{\\"ok\\": 1}"}}]}""");

        String answer = provider(Map.of()).chat(new ChatRequest("m", List.of(ChatMessage.user("hi")), List.of(), null,
                null, null, null)).message().content();

        assertThat(answer).isEqualTo("{\"ok\": 1}");
    }

    @Test
    void neverStreamsTheModelsThinking() {
        stub.sse("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"hmm\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"Hello\"}}]}\n\ndata: [DONE]\n\n");

        try (Stream<ChatChunk> stream = provider(Map.of()).stream(
                new ChatRequest("m", List.of(ChatMessage.user("hi")), List.of(), null, null, null, null))) {
            assertThat(stream).filteredOn(ChatChunk.Token.class::isInstance)
                    .extracting(c -> ((ChatChunk.Token) c).text()).containsExactly("Hello");
        }
    }

    @Test
    void omitsDimensionsForModelsThatRejectThem() {
        stub.fixture("openai/embeddings.json");

        provider(Map.of()).embed(new EmbeddingRequest("nemotron", List.of("a", "b"), null));

        assertThat(stub.lastRequest().json().has("dimensions")).isFalse();
    }

    @Test
    void classifiesErrorsSoTheRouterKnowsWhetherToFallBack() {
        stub.json(429, "{\"error\":{\"message\":\"Rate limit reached\"}}")
                .json(400, "{\"error\":{\"message\":\"messages: field required\"}}")
                .json(503, "<html>bad gateway</html>");
        OpenAiCompatibleProvider provider = provider(Map.of());
        ChatRequest request = ChatRequest.of(List.of(ChatMessage.user("hi"))).withModel("m");

        assertThatThrownBy(() -> provider.chat(request)).isInstanceOfSatisfying(ProviderException.class, e -> {
            assertThat(e.kind()).isEqualTo(ProviderException.Kind.RATE_LIMITED);
            assertThat(e.retryable()).isTrue();
        });
        assertThatThrownBy(() -> provider.chat(request)).isInstanceOfSatisfying(ProviderException.class, e -> {
            assertThat(e.kind()).isEqualTo(ProviderException.Kind.BAD_REQUEST);
            assertThat(e.retryable()).isFalse();
            assertThat(e.getMessage()).contains("messages: field required");
        });
        assertThatThrownBy(() -> provider.chat(request)).isInstanceOfSatisfying(ProviderException.class, e -> {
            assertThat(e.kind()).isEqualTo(ProviderException.Kind.SERVER_ERROR);
            assertThat(e.getMessage()).doesNotContain("html");
        });
    }

    @Test
    void streamErrorsSurfaceBeforeAnyChunk() {
        stub.json(503, "{\"error\":{\"message\":\"overloaded\"}}");

        assertThatThrownBy(() -> provider(Map.of()).stream(ChatRequest.of(List.of(ChatMessage.user("hi"))).withModel("m")))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.status()).isEqualTo(503));
    }

    @Test
    void timeoutsAndRefusedConnectionsAreRetryable() {
        stub.delayed(1500, "{}");
        OpenAiCompatibleProvider slow = new OpenAiCompatibleProvider(new ProviderSettings("slow", "openai", stub.baseUrl(),
                "k", Map.of(), Map.of(), Duration.ofMillis(300), List.of()), JSON);
        assertThatThrownBy(() -> slow.chat(ChatRequest.of(List.of(ChatMessage.user("hi"))).withModel("m")))
                .isInstanceOfSatisfying(ProviderException.class, e -> {
                    assertThat(e.kind()).isEqualTo(ProviderException.Kind.TIMEOUT);
                    assertThat(e.retryable()).isTrue();
                });

        OpenAiCompatibleProvider down = new OpenAiCompatibleProvider(new ProviderSettings("down", "openai",
                "http://127.0.0.1:1", "k", Map.of(), Map.of(), Duration.ofSeconds(2), List.of()), JSON);
        assertThatThrownBy(() -> down.chat(ChatRequest.of(List.of(ChatMessage.user("hi"))).withModel("m")))
                .isInstanceOfSatisfying(ProviderException.class,
                        e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.CONNECTION));
    }
}
