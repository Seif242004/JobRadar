package com.jobradar.llmgateway.application;

import static com.jobradar.llmgateway.application.Fakes.model;
import static com.jobradar.llmgateway.application.Fakes.registered;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.llmgateway.application.Fakes.BudgetLimitsSpec;
import com.jobradar.llmgateway.application.Fakes.Harness;
import com.jobradar.llmgateway.application.Fakes.ScriptedProvider;
import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EmbeddingServiceTest {

    private final ScriptedProvider primary = new ScriptedProvider("primary");
    private final ScriptedProvider fallback = new ScriptedProvider("fallback");
    private final Harness h = new Harness(List.of(
            registered(primary, true, model("primary", "e1", 0.1, 0, Capability.EMBEDDING)),
            registered(fallback, true, model("fallback", "e2", 0, 0, Capability.EMBEDDING))),
            Map.of("embedding", List.of("primary/e1", "fallback/e2")), BudgetLimitsSpec.NONE);

    private EmbeddingResult embed(int dims, String... texts) {
        return h.embeddings.embed(new EmbedCommand("embedding", UUID.randomUUID(), "test", List.of(texts), dims));
    }

    private static double norm(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += x * x;
        }
        return Math.sqrt(sum);
    }

    @Test
    void alwaysReturnsTheRequestedDimensionsNormalised() {
        EmbeddingResult padded = embed(6, "java", "kotlin");
        EmbeddingResult truncated = embed(2, "java");

        assertThat(padded.vectors()).allSatisfy(v -> {
            assertThat(v).hasSize(6);
            assertThat(norm(v)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
            assertThat(v[4]).isZero();
        });
        assertThat(truncated.vectors().getFirst()).hasSize(2);
        assertThat(truncated.dimensions()).isEqualTo(2);
    }

    @Test
    void cachesVectorsPerModelAndOnlyEmbedsMisses() {
        embed(8, "java");
        EmbeddingResult second = embed(8, "java", "rust", "rust");

        assertThat(primary.embeddingRequests).hasSize(2);
        assertThat(primary.embeddingRequests.get(1).inputs()).containsExactly("rust");
        assertThat(second.vectors()).hasSize(3);
        assertThat(second.cached()).isFalse();

        EmbeddingResult allCached = embed(8, "rust", "java");
        assertThat(allCached.cached()).isTrue();
        assertThat(primary.embeddingRequests).hasSize(2);
    }

    @Test
    void aModelThatRejectsTheTextLeavesItToTheNextOne() {
        primary.fails(ProviderException.fromStatus("primary", 400, "input_type is required"));

        EmbeddingResult result = embed(4, "java");

        assertThat(result.provider()).isEqualTo("fallback");
        assertThat(result.attempts().getFirst().reason()).isEqualTo("http_400");
    }

    @Test
    void aHostedModelThatIsDownIsNotTheCallersFault() {
        ProviderException down = ProviderException.fromStatus("primary", 400,
                "Function id 'x': DEGRADED function cannot be invoked");
        assertThat(down.kind()).isEqualTo(ProviderException.Kind.SERVER_ERROR);
        assertThat(down.about()).isEqualTo("degraded");
        // What was sent never reaches the log, only the known words.
        assertThat(ProviderException.fromStatus("primary", 422, "bad dimensions for 'Led a team'").about())
                .isEqualTo("dimensions");
    }

    @Test
    void fallsBackToTheNextModelWhenTheFirstFails() {
        primary.fails(ProviderException.fromStatus("primary", 503, null));

        EmbeddingResult result = embed(4, "java");

        assertThat(result.provider()).isEqualTo("fallback");
        assertThat(result.attempts()).hasSize(2);
    }

    @Test
    void sendsNoContactDetails() {
        embed(4, "Built an API, nour@example.com, +20 100 000 0000");

        assertThat(primary.embeddingRequests).singleElement().satisfies(r ->
                assertThat(r.inputs()).containsExactly("Built an API, [contact hidden], [contact hidden]"));
    }

    /** Seen live: a retired embedding model failed on every posting, and tailoring got the mock instead of the AI. */
    @Test
    void anEmbeddingModelThatKeepsFailingDoesNotStopTheSameProvidersChat() {
        Harness both = new Harness(List.of(
                registered(primary, true, model("primary", "e1", 0, 0, Capability.EMBEDDING), model("primary", "c1", 0, 0)),
                registered(fallback, true, model("fallback", "e2", 0, 0, Capability.EMBEDDING), model("fallback", "c2", 0, 0))),
                Map.of("embedding", List.of("primary/e1", "fallback/e2"), "smart", List.of("primary/c1", "fallback/c2")),
                BudgetLimitsSpec.NONE);
        for (int i = 0; i < 30; i++) {
            primary.fails(ProviderException.fromStatus("primary", 503, null));
        }
        for (int i = 0; i < 30; i++) {
            both.embeddings.embed(new EmbedCommand("embedding", null, "embed", List.of("posting " + i), 4));
        }
        // Its own breaker opened: most of the 30 never reached the provider.
        assertThat(primary.embeddingRequests).hasSizeLessThan(30);
        primary.reset();
        primary.answers("a plan");

        ChatResult plan = both.chat.chat(new ChatCommand("smart", UUID.randomUUID(), "tailor-plan",
                ChatRequest.of(List.of(ChatMessage.user("fit this")))));

        assertThat(plan.provider()).isEqualTo("primary");
    }

    @Test
    void validatesInputs() {
        assertThatThrownBy(() -> embed(4)).isInstanceOf(LlmGatewayException.class);
        assertThatThrownBy(() -> embed(4, "ok", " ")).isInstanceOf(LlmGatewayException.class);
        assertThatThrownBy(() -> embed(100_000, "ok")).isInstanceOf(LlmGatewayException.class);
        assertThatThrownBy(() -> h.embeddings.embed(new EmbedCommand("embedding", null, "t",
                Collections.nCopies(257, "x"), 4))).isInstanceOf(LlmGatewayException.class);
    }

    @Test
    void defaultsTo1024Dimensions() {
        EmbeddingResult result = embed(0, "java");

        assertThat(result.vectors().getFirst()).hasSize(1024);
    }
}
