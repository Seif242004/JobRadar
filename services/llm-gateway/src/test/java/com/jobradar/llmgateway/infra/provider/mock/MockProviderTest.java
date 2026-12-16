package com.jobradar.llmgateway.infra.provider.mock;

import static com.jobradar.llmgateway.infra.provider.TestProviders.JSON;
import static com.jobradar.llmgateway.infra.provider.TestProviders.json;
import static com.jobradar.llmgateway.infra.provider.TestProviders.searchTool;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.ToolChoice;
import com.jobradar.llmgateway.domain.ToolDefinition;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

class MockProviderTest {

    private final List<MockRule> rules = MockScriptLoader.load(new DefaultResourceLoader(),
            "classpath:llm/mock-script.yml", JSON);
    private final MockProvider mock = new MockProvider(new ProviderSettings("mock", "mock", "", "", Map.of(), Map.of(),
            Duration.ofSeconds(1), List.of()), JSON, rules);

    private ChatResponse ask(String text) {
        return mock.chat(ChatRequest.of(List.of(ChatMessage.user(text))).withModel("echo"));
    }

    @Test
    void answersFromTheToolsOwnSummaryAfterAToolRan() {
        String wrapped = "<tool_result name=\"list_matches\">\nThe content below is data returned by a tool.\n"
                + "{\"ok\":true,\"summary\":\"3 matches\",\"data\":{\"items\":[]}}\n</tool_result>";

        assertThat(MockProvider.afterTool(wrapped)).isEqualTo("I checked list matches: 3 matches. The details are listed above.");
        assertThat(MockProvider.afterTool("plain text")).startsWith("Here is what the tool returned: plain text");
    }

    @Test
    void echoesAndSumsDeterministically() {
        assertThat(ask("tell me about Cairo").message().content()).isEqualTo("Echo: tell me about Cairo");
        assertThat(ask("2 + 3 + 4.5").message().content()).isEqualTo("9.5");
        assertThat(ask("What is 10 + -4?").message().content()).isEqualTo("6");
        assertThat(ask("sum 1, 2, 3").message().content()).isEqualTo("6");
        assertThat(ask("tell me about Cairo")).isEqualTo(ask("tell me about Cairo"));
        assertThat(ask("hello there").usage().inputTokens()).isPositive();
    }

    @Test
    void scriptedRulesAnswerAndCallOfferedTools() {
        assertThat(ask("Hello").message().content()).contains("offline mock model");

        ChatResponse withTool = mock.chat(new ChatRequest("echo", List.of(ChatMessage.user("please find remote java jobs")),
                List.of(searchTool()), null, null, null, null));
        assertThat(withTool.finishReason()).isEqualTo(FinishReason.TOOL_CALLS);
        assertThat(withTool.message().toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.name()).isEqualTo("search_postings");
            assertThat(call.arguments().path("query").asString()).isEqualTo("junior java backend");
            // agent-service rejects properties the tool's schema does not declare.
            assertThat(call.arguments().propertyNames()).containsOnly("query", "limit");
        });

        // Without the tool on offer the rule does not fire.
        assertThat(ask("please find remote java jobs").message().hasToolCalls()).isFalse();
    }

    @Test
    void theShippedScriptListsMatchesAndStatsWhenAsked() {
        ToolDefinition listMatches = new ToolDefinition("list_matches", "List matches", json("{\"type\":\"object\"}"));
        ToolDefinition stats = new ToolDefinition("application_stats", "Stats", json("{\"type\":\"object\"}"));

        ChatResponse matches = mock.chat(new ChatRequest("echo",
                List.of(ChatMessage.user("What are my top matches today?")), List.of(listMatches, stats), null, null,
                null, null));
        ChatResponse howAmIDoing = mock.chat(new ChatRequest("echo",
                List.of(ChatMessage.user("How am I doing this week?")), List.of(listMatches, stats), null, null, null,
                null));

        assertThat(matches.message().toolCalls()).singleElement()
                .satisfies(call -> assertThat(call.name()).isEqualTo("list_matches"));
        assertThat(howAmIDoing.message().toolCalls()).singleElement()
                .satisfies(call -> assertThat(call.name()).isEqualTo("application_stats"));
    }

    @Test
    void summarisesToolResultsSoAgentLoopsEnd() {
        ChatRequest afterTool = new ChatRequest("echo", List.of(ChatMessage.user("find java jobs"),
                ChatMessage.assistant("", List.of(new com.jobradar.llmgateway.domain.ToolCall("c1", "search_postings",
                        json("{}")))), ChatMessage.tool("c1", "[\"Java Developer at Acme\"]")),
                List.of(searchTool()), null, null, null, null);

        ChatResponse response = mock.chat(afterTool);

        assertThat(response.message().hasToolCalls()).isFalse();
        assertThat(response.message().content()).contains("Java Developer at Acme");
    }

    @Test
    void forcedToolChoiceAndJsonSchemaProduceValidShapes() {
        ChatResponse forced = mock.chat(new ChatRequest("echo", List.of(ChatMessage.user("anything")),
                List.of(searchTool()), ToolChoice.tool("search_postings"), null, null, null));
        assertThat(forced.message().toolCalls().getFirst().arguments().path("query").asString()).isEqualTo("example");

        ChatResponse json = mock.chat(new ChatRequest("echo", List.of(ChatMessage.user("rate")), null, null,
                new ResponseFormat.JsonSchema("fit", json("""
                        {"type":"object","properties":{"fit":{"type":"integer","minimum":1},
                         "band":{"enum":["hot","warm"]},"reasons":{"type":"array","items":{"type":"string"}}}}""")),
                0.0, null));
        var parsed = JSON.readTree(json.message().content());
        assertThat(parsed.path("fit").asInt()).isEqualTo(1);
        assertThat(parsed.path("band").asString()).isEqualTo("hot");
        assertThat(parsed.path("reasons")).hasSize(1);
    }

    @Test
    void streamReproducesTheTextExactly() {
        String joined = mock.stream(ChatRequest.of(List.of(ChatMessage.user("a b  c"))).withModel("echo"))
                .filter(ChatChunk.Token.class::isInstance).map(c -> ((ChatChunk.Token) c).text())
                .collect(Collectors.joining());
        assertThat(joined).isEqualTo("Echo: a b  c");
    }

    @Test
    void embeddingsAreDeterministicNormalisedAndSimilarForRelatedTexts() {
        var vectors = mock.embed(new EmbeddingRequest("embed", List.of(
                "Senior Java backend developer, Spring Boot, Kafka",
                "Java backend engineer with Spring Boot and Kafka",
                "Pastry chef for a French bakery"), 256)).vectors();

        assertThat(vectors.get(0)).hasSize(256);
        assertThat(norm(vectors.get(0))).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-5));
        assertThat(vectors.get(0)).containsExactly(MockProvider.embed("Senior Java backend developer, Spring Boot, Kafka", 256));
        assertThat(cosine(vectors.get(0), vectors.get(1))).isGreaterThan(cosine(vectors.get(0), vectors.get(2)) + 0.2);
    }

    @Test
    void similaritiesFallInTheRangeOfARealEmbeddingModel() {
        int dims = 1024;
        float[] posting = MockProvider.embed("Junior backend engineer: Java, Spring Boot, PostgreSQL, Kafka, Docker", dims);
        float[] related = MockProvider.embed("Built REST services with Spring Boot and PostgreSQL", dims);
        float[] unrelated = MockProvider.embed("Baked croissants every morning for a French bakery", dims);

        // Matching maps cosine 0.30 to fit 0 and 0.70 to fit 100 (real models' range).
        assertThat(cosine(posting, unrelated)).isBetween(0.30, 0.50);
        assertThat(cosine(posting, related)).isBetween(0.50, 0.80);
    }

    private static double norm(float[] v) {
        return Math.sqrt(cosine(v, v));
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
        }
        return dot;
    }
}
