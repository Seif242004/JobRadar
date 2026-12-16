package com.jobradar.llmgateway.infra.provider.gemini;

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

class GeminiProviderTest {

    private final StubServer stub = new StubServer();
    private final GeminiProvider provider = new GeminiProvider(
            settings("gemini", "gemini", stub.baseUrl() + "/v1beta", Map.of(), model("gemini", "gemini-2.5-flash", Map.of())),
            JSON);

    @AfterEach
    void stop() {
        stub.close();
    }

    @Test
    void translatesSystemInstructionFunctionsAndFunctionResponses() {
        stub.fixture("gemini/generate-function-call.json");
        ChatRequest request = new ChatRequest("gemini-2.5-flash", conversation(), List.of(searchTool()), null, null,
                0.3, 800);

        ChatResponse response = provider.chat(request);

        StubServer.Recorded sent = stub.lastRequest();
        assertThat(sent.path()).isEqualTo("/v1beta/models/gemini-2.5-flash:generateContent");
        assertThat(sent.header("x-goog-api-key")).isEqualTo("test-key");
        JsonNode body = sent.json();
        assertThat(body.path("systemInstruction").path("parts").get(0).path("text").asString())
                .isEqualTo("You are JobRadar's copilot.");
        JsonNode contents = body.path("contents");
        assertThat(contents).hasSize(3);
        assertThat(contents.get(1).path("role").asString()).isEqualTo("model");
        assertThat(contents.get(1).path("parts").get(0).path("functionCall").path("name").asString())
                .isEqualTo("search_postings");
        JsonNode functionResponse = contents.get(2).path("parts").get(0).path("functionResponse");
        assertThat(functionResponse.path("name").asString()).isEqualTo("search_postings");
        assertThat(functionResponse.path("response").path("content").get(0).path("title").asString())
                .isEqualTo("Java Developer");
        JsonNode declaration = body.path("tools").get(0).path("functionDeclarations").get(0);
        assertThat(declaration.path("parameters").has("additionalProperties")).isFalse();
        assertThat(declaration.path("parameters").path("properties").path("limit").path("type").asString())
                .isEqualTo("integer");
        assertThat(declaration.path("parameters").path("properties").path("limit").path("nullable").asBoolean()).isTrue();
        assertThat(body.path("toolConfig").path("functionCallingConfig").path("mode").asString()).isEqualTo("AUTO");
        assertThat(body.path("generationConfig").path("maxOutputTokens").asInt()).isEqualTo(800);

        assertThat(response.message().content()).isEmpty();
        assertThat(response.message().toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.name()).isEqualTo("search_postings");
            assertThat(call.arguments().path("query").asString()).isEqualTo("java backend");
        });
        assertThat(response.finishReason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(response.usage().inputTokens()).isEqualTo(77);
        assertThat(response.usage().outputTokens()).isEqualTo(12);
    }

    @Test
    void sendsSanitizedResponseSchemaForJson() {
        stub.fixture("gemini/generate-function-call.json");
        JsonNode schema = json("""
                {"$schema":"https://json-schema.org/draft/2020-12/schema","type":"object","additionalProperties":false,
                 "properties":{"fit":{"type":"integer","minimum":0}}}""");

        provider.chat(new ChatRequest("gemini-2.5-flash", List.of(ChatMessage.user("rate")), null, null,
                new ResponseFormat.JsonSchema("fit", schema), 0.0, null));

        JsonNode generation = stub.lastRequest().json().path("generationConfig");
        assertThat(generation.path("responseMimeType").asString()).isEqualTo("application/json");
        assertThat(generation.path("responseSchema").has("$schema")).isFalse();
        assertThat(generation.path("responseSchema").has("additionalProperties")).isFalse();
        assertThat(generation.path("responseSchema").path("properties").path("fit").path("minimum").asInt()).isZero();
    }

    @Test
    void streamsWithAltSse() {
        stub.fixture("gemini/stream.sse");
        List<ChatChunk> chunks;
        try (Stream<ChatChunk> stream = provider.stream(ChatRequest.of(List.of(ChatMessage.user("hi")))
                .withModel("gemini-2.5-flash"))) {
            chunks = stream.toList();
        }

        assertThat(stub.lastRequest().path()).isEqualTo("/v1beta/models/gemini-2.5-flash:streamGenerateContent");
        assertThat(stub.lastRequest().query()).isEqualTo("alt=sse");
        assertThat(chunks).filteredOn(ChatChunk.Token.class::isInstance)
                .extracting(c -> ((ChatChunk.Token) c).text()).containsExactly("Hello", " there", "!");
        ChatChunk.Finished finished = (ChatChunk.Finished) chunks.getLast();
        assertThat(finished.reason()).isEqualTo(FinishReason.STOP);
        assertThat(finished.usage().outputTokens()).isEqualTo(3);
    }

    @Test
    void batchEmbedsWithOutputDimensionality() {
        stub.fixture("gemini/batch-embed.json");

        EmbeddingResponse response = provider.embed(new EmbeddingRequest("gemini-embedding-001", List.of("a", "b"), 1024));

        StubServer.Recorded sent = stub.lastRequest();
        assertThat(sent.path()).isEqualTo("/v1beta/models/gemini-embedding-001:batchEmbedContents");
        JsonNode first = sent.json().path("requests").get(0);
        assertThat(first.path("model").asString()).isEqualTo("models/gemini-embedding-001");
        assertThat(first.path("outputDimensionality").asInt()).isEqualTo(1024);
        assertThat(response.vectors()).hasSize(2);
        assertThat(response.vectors().get(0)).containsExactly(3.0f, 4.0f, 0.0f, 0.0f);
        assertThat(response.usage().inputTokens()).isPositive();
    }
}
