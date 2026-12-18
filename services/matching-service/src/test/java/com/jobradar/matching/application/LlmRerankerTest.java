package com.jobradar.matching.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.matching.Fixtures;
import com.jobradar.matching.config.MatchingProperties;
import com.jobradar.matching.application.port.ChatGateway;
import com.jobradar.matching.application.port.ChatGateway.Prompt;
import com.jobradar.matching.application.port.ChatGateway.Reply;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.domain.NearBullet;
import com.jobradar.matching.domain.RerankVerdict;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

class LlmRerankerTest {

    private final ChatGateway chat = mock(ChatGateway.class);
    private final LlmReranker reranker = new LlmReranker(chat, Fixtures.properties(), JsonMapper.builder().build());
    private final UUID userId = UUID.randomUUID();
    private final List<NearBullet> nearest = List.of(new NearBullet(UUID.randomUUID(), "Built a Spring Boot API", 0.6));

    @Test
    void overThePerMinuteLimitTheRerankIsSkippedUntilTheWindowMoves() {
        var base = Fixtures.properties();
        var properties = new MatchingProperties(base.fit(), base.weights(),
                new MatchingProperties.Rerank("fast", 200, 2), base.sourcePriors(), base.defaultSourcePrior(),
                base.clients());
        AtomicLong now = new AtomicLong();
        var limited = new LlmReranker(chat, properties, JsonMapper.builder().build(), now::get);
        when(chat.complete(any())).thenReturn(new Reply("{\"fit\": 70, \"reason\": \"ok\"}", "m"));
        var posting = Fixtures.internship(Duration.ZERO);

        assertThat(limited.rerank(userId, posting, nearest).degraded()).isNull();
        assertThat(limited.rerank(userId, posting, nearest).degraded()).isNull();
        assertThat(limited.rerank(userId, posting, nearest).degraded()).isEqualTo("llm:rate-limited");
        verify(chat, times(2)).complete(any());

        now.addAndGet(TimeUnit.SECONDS.toNanos(61));
        assertThat(limited.rerank(userId, posting, nearest).degraded()).isNull();
    }

    @Test
    void aValidReplyIsAcceptedOnTheFirstCall() {
        when(chat.complete(any())).thenReturn(new Reply("{\"fit\": 77, \"reason\": \"Good Java match.\"}", "m"));

        var outcome = reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest);

        assertThat(outcome.verdict()).contains(new RerankVerdict(77, "Good Java match."));
        assertThat(outcome.degraded()).isNull();
        assertThat(outcome.model()).isEqualTo("m");
        verify(chat, times(1)).complete(any());
    }

    @Test
    void theOfflineMockIsNotTakenAsAVerdict() {
        // The mock fills a schema with placeholders: fit 0, reason "example".
        when(chat.complete(any())).thenReturn(new Reply("{\"fit\": 0, \"reason\": \"example\"}", "echo", "mock"));

        var outcome = reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest);

        assertThat(outcome.verdict()).isEmpty();
        assertThat(outcome.degraded()).isEqualTo("llm:mock");
        assertThat(outcome.model()).isEqualTo("echo");
        verify(chat, times(1)).complete(any());
    }

    @Test
    void thePromptCarriesThePostingTheBulletsAndTheSchema() {
        when(chat.complete(any())).thenReturn(new Reply("{\"fit\": 77, \"reason\": \"ok\"}", "m"));
        var captor = ArgumentCaptor.forClass(Prompt.class);

        reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest);

        verify(chat).complete(captor.capture());
        Prompt prompt = captor.getValue();
        assertThat(prompt.userId()).isEqualTo(userId);
        assertThat(prompt.purpose()).isEqualTo("rerank");
        assertThat(prompt.schemaName()).isEqualTo("rerank_verdict");
        assertThat(prompt.schema()).containsEntry("required", List.of("fit", "reason"));
        assertThat(prompt.messages().getFirst().role()).isEqualTo("system");
        assertThat(prompt.messages().get(1).content())
                .contains("POSTING\nBackend Engineering Intern\nAcme")
                .contains("CANDIDATE BULLETS\n- Built a Spring Boot API");
    }

    @Test
    void anObjectWrappedInProseOrCodeFencesIsStillRead() {
        when(chat.complete(any())).thenReturn(new Reply("```json\n{\"fit\": 64, \"reason\": \"Decent.\"}\n```", "m"));

        assertThat(reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest).verdict())
                .contains(new RerankVerdict(64, "Decent."));
    }

    @Test
    void anInvalidReplyIsRetriedOnceWithANudge() {
        when(chat.complete(any()))
                .thenReturn(new Reply("I think it is a good fit!", "m"))
                .thenReturn(new Reply("{\"fit\": 70, \"reason\": \"Fine.\"}", "m"));
        var captor = ArgumentCaptor.forClass(Prompt.class);

        var outcome = reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest);

        assertThat(outcome.verdict()).contains(new RerankVerdict(70, "Fine."));
        verify(chat, times(2)).complete(captor.capture());
        List<ChatGateway.Message> retry = captor.getAllValues().get(1).messages();
        assertThat(retry).hasSize(4);
        assertThat(retry.get(2)).isEqualTo(new ChatGateway.Message("assistant", "I think it is a good fit!"));
        assertThat(retry.get(3).content()).isEqualTo(LlmReranker.RETRY_PROMPT);
    }

    @Test
    void twoInvalidRepliesGiveUpAndSaySo() {
        when(chat.complete(any())).thenReturn(new Reply("{\"fit\": 150, \"reason\": \"Too good.\"}", "m"));

        var outcome = reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest);

        assertThat(outcome.verdict()).isEmpty();
        assertThat(outcome.degraded()).isEqualTo("llm:invalid-response");
        verify(chat, times(2)).complete(any());
    }

    @Test
    void aReasonLongerThan140CharactersViolatesTheSchema() {
        when(chat.complete(any())).thenReturn(new Reply("{\"fit\": 50, \"reason\": \"" + "x".repeat(141) + "\"}", "m"));

        assertThat(reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest).degraded())
                .isEqualTo("llm:invalid-response");
    }

    @Test
    void aGatewayRefusalIsNotRetried() {
        when(chat.complete(any())).thenThrow(new DownstreamException("llm-gateway", "unavailable", "503"));

        var outcome = reranker.rerank(userId, Fixtures.internship(Duration.ZERO), nearest);

        assertThat(outcome.verdict()).isEmpty();
        assertThat(outcome.degraded()).isEqualTo("llm:unavailable");
        verify(chat, times(1)).complete(any());
    }

    @Test
    void parseRejectsWrongTypes() {
        assertThat(reranker.parse("{\"fit\": \"80\", \"reason\": \"x\"}")).isEmpty();
        assertThat(reranker.parse("{\"fit\": 80, \"reason\": 3}")).isEmpty();
        assertThat(reranker.parse("{not json}")).isEmpty();
        assertThat(reranker.parse(null)).isEmpty();
    }
}
