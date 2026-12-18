package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.ChatGateway;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.RankerGateway;
import com.jobradar.matching.domain.HeuristicRanker;
import com.jobradar.matching.domain.NearBullet;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.Track;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.DoubleStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

class MatchScorerTest {

    private final BulletStore bullets = mock(BulletStore.class);
    private final MatchStore matches = mock(MatchStore.class);
    private final RankerGateway ranker = mock(RankerGateway.class);
    private final ChatGateway chat = mock(ChatGateway.class);
    private final List<Object> published = new ArrayList<>();
    private final ApplicationEventPublisher events = published::add;

    private final Track backend = new Track(UUID.randomUUID(), "Backend", List.of("Backend Engineer"), List.of("spring"));
    private final UserMatchingProfile user =
            new UserMatchingProfile(UUID.randomUUID(), Fixtures.student(), List.of(backend), List.of());
    private final PostingSnapshot posting = Fixtures.internship(Duration.ofMinutes(30));

    private MatchScorer scorer;

    @BeforeEach
    void setUp() {
        var properties = Fixtures.properties();
        var reranker = new LlmReranker(chat, properties, JsonMapper.builder().build());
        scorer = new MatchScorer(bullets, matches, ranker, reranker, new MatchRecorder(matches, events), properties,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void allThreeSignalsAreBlendedAndTheMatchAndItsEventAreRecorded() {
        nearestWithMean(0.62); // embedding fit 80
        rankerAnswers(0.6);
        llmAnswers("{\"fit\": 90, \"reason\": \"Spring Boot internship matches the Acme bullets.\"}");

        ScoredMatch scored = scorer.score(user, posting, ScoreOptions.FRESH);

        MatchRecord m = scored.record();
        assertThat(m.embeddingFit()).isCloseTo(80.0, within(1e-6));
        assertThat(m.rankerScore()).isCloseTo(60.0, within(1e-6));
        assertThat(m.llmFit()).isEqualTo(90.0);
        assertThat(m.fitScore()).isCloseTo(80.0, within(1e-6)); // 0.4*80 + 0.2*60 + 0.4*90
        assertThat(m.features()).containsEntry("llmFit", 0.9);
        assertThat(m.trackId()).isEqualTo(backend.id());
        assertThat(m.bestBulletIds()).hasSize(5);
        assertThat(m.modelVersion()).isEqualTo("ranker=global-v3;llm=llama-3.3");
        assertThat(m.explanation().degraded()).isEmpty();
        assertThat(m.explanation().reason()).isEqualTo("Spring Boot internship matches the Acme bullets.");
        assertThat(m.explanation().eligibility()).isEqualTo("In Egypt, internship");

        // 30 minutes old with fit 80: hot, priority = 80 * 0.5^(0.5 / 6)
        assertThat(scored.band()).isEqualTo(Band.HOT);
        assertThat(scored.priority()).isCloseTo(80 * Math.pow(0.5, 0.5 / 6), within(1e-6));
        verify(matches).upsert(m);
        assertThat(published).singleElement().isInstanceOfSatisfying(MatchScored.class, e -> {
            assertThat(e.userId()).isEqualTo(user.userId());
            assertThat(e.postingId()).isEqualTo(posting.id());
            assertThat(e.eligible()).isTrue();
            assertThat(e.band()).isEqualTo(Band.HOT);
            assertThat(e.ageMinutes()).isEqualTo(30);
            assertThat(e.rankerScore()).isCloseTo(60.0, within(1e-6));
            assertThat(e.reason()).isEqualTo("Spring Boot internship matches the Acme bullets.");
        });
    }

    @Test
    void theRankerSeesTheFeaturesWithoutAnLlmFit() {
        nearestWithMean(0.62);
        rankerAnswers(0.6);
        llmAnswers("{\"fit\": 90, \"reason\": \"ok\"}");

        scorer.score(user, posting, ScoreOptions.FRESH);

        verify(ranker).score(eq(user.userId()), eq(posting.id()),
                org.mockito.ArgumentMatchers.argThat(features -> features.containsKey("llmFit") && features.get("llmFit") == null));
    }

    @Test
    void anIneligiblePostingCostsNoModelCallAndIsAnnouncedAsIneligible() {
        PostingSnapshot senior = Fixtures.posting("Senior Backend Engineer", "Cairo", null, "Fresh graduates.");

        ScoredMatch scored = scorer.score(user, senior, ScoreOptions.FRESH);

        assertThat(scored.band()).isEqualTo(Band.INELIGIBLE);
        assertThat(scored.record().eligible()).isFalse();
        assertThat(scored.record().ineligibleReason()).isEqualTo("Senior role for an entry-level profile");
        verifyNoInteractions(bullets, ranker, chat);
        assertThat(published).singleElement().isInstanceOfSatisfying(MatchScored.class, e -> {
            assertThat(e.eligible()).isFalse();
            assertThat(e.band()).isEqualTo(Band.INELIGIBLE);
            assertThat(e.fitScore()).isNull();
        });
    }

    @Test
    void withoutTheRankerItsHeuristicStandsInAndTheExplanationSaysSo() {
        nearestWithMean(0.62);
        when(ranker.score(any(), any(), any())).thenThrow(new DownstreamException("ranker-service", "unavailable", "down"));
        llmAnswers("{\"fit\": 90, \"reason\": \"ok\"}");

        MatchRecord m = scorer.score(user, posting, ScoreOptions.FRESH).record();

        assertThat(m.rankerScore()).isNotNull().isBetween(0.0, 100.0);
        assertThat(m.fitScore()).isCloseTo(0.4 * 80 + 0.2 * m.rankerScore() + 0.4 * 90, within(1e-6));
        assertThat(m.explanation().weights().ranker()).isCloseTo(0.2, within(1e-9));
        assertThat(m.explanation().degraded()).containsExactly("ranker:unavailable");
        assertThat(m.modelVersion()).startsWith("ranker=" + HeuristicRanker.VERSION);
    }

    @Test
    void anExhaustedLlmBudgetKeepsTheOtherSignalsAndIsNotRetried() {
        nearestWithMean(0.62);
        rankerAnswers(0.6);
        when(chat.complete(any())).thenThrow(new DownstreamException("llm-gateway", "budget-exhausted", "429"));

        MatchRecord m = scorer.score(user, posting, ScoreOptions.FRESH).record();

        assertThat(m.llmFit()).isNull();
        assertThat(m.fitScore()).isCloseTo((0.4 * 80 + 0.2 * 60) / 0.6, within(1e-6));
        assertThat(m.explanation().degraded()).containsExactly("llm:budget-exhausted");
        assertThat(m.explanation().reason()).isEqualTo("Embedding match with 5 profile bullets");
        verify(chat, times(1)).complete(any());
    }

    @Test
    void withNeitherRankerNorLlmTheEmbeddingAndTheHeuristicMakeTheFit() {
        nearestWithMean(0.62);
        when(ranker.score(any(), any(), any())).thenThrow(new DownstreamException("ranker-service", "unavailable", "down"));
        when(chat.complete(any())).thenThrow(new DownstreamException("llm-gateway", "unavailable", "503"));

        MatchRecord m = scorer.score(user, posting, ScoreOptions.FRESH).record();

        assertThat(m.fitScore()).isCloseTo((0.4 * 80 + 0.2 * m.rankerScore()) / 0.6, within(1e-6));
        assertThat(m.explanation().degraded()).containsExactly("ranker:unavailable", "llm:unavailable");
    }

    @Test
    void postingsBelowFit55AreNotSentToTheLlm() {
        nearestWithMean(0.50); // embedding fit 50
        rankerAnswers(0.4);

        MatchRecord m = scorer.score(user, posting, ScoreOptions.FRESH).record();

        verifyNoInteractions(chat);
        assertThat(m.llmFit()).isNull();
        assertThat(m.explanation().degraded()).isEmpty();
        assertThat(m.fitScore()).isCloseTo((0.4 * 50 + 0.2 * 40) / 0.6, within(1e-6));
    }

    @Test
    void withoutEmbeddingsOrRankerThereIsNoFitAndFreshnessAloneDecides() {
        when(bullets.nearest(any(), any(), anyInt())).thenReturn(List.of());
        when(ranker.score(any(), any(), any())).thenThrow(new DownstreamException("ranker-service", "unavailable", "down"));

        ScoredMatch scored = scorer.score(user, posting, new ScoreOptions(false, List.of("embedding:unavailable")));

        assertThat(scored.record().fitScore()).isNull();
        assertThat(scored.band()).isEqualTo(Band.HOT); // a null fit does not block the hot band (v1)
        assertThat(scored.priority()).isZero();
        assertThat(scored.record().explanation().degraded()).containsExactly("embedding:unavailable", "ranker:unavailable");
        assertThat(scored.record().explanation().reason()).isEqualTo("No fit score yet: ranked by freshness alone");
        verifyNoInteractions(chat);
    }

    @Test
    void aPreviousLlmVerdictIsReusedWhenAsked() {
        nearestWithMean(0.62);
        rankerAnswers(0.6);
        MatchRecord previous = new MatchRecord(user.userId(), posting.id(), true, null, 80.0, 60.0, 70.0, "Earlier verdict",
                74.0, null, null, null, List.of(), 0, "HOT", NOW.minusSeconds(60), null, null);
        when(matches.find(user.userId(), posting.id())).thenReturn(Optional.of(new MatchStore.StoredMatch(previous, posting)));

        MatchRecord m = scorer.score(user, posting, new ScoreOptions(true, List.of())).record();

        verifyNoInteractions(chat);
        assertThat(m.llmFit()).isEqualTo(70.0);
        assertThat(m.llmReason()).isEqualTo("Earlier verdict");
    }

    @Test
    void theBandAndPriorityComeFromTheInjectedClock() {
        nearestWithMean(0.62);
        rankerAnswers(0.6);
        llmAnswers("{\"fit\": 90, \"reason\": \"ok\"}");
        PostingSnapshot threeHoursOld = Fixtures.internship(Duration.ofHours(3));

        ScoredMatch scored = scorer.score(user, threeHoursOld, ScoreOptions.FRESH);

        assertThat(scored.band()).isEqualTo(Band.WARM);
        assertThat(scored.priority()).isCloseTo(80 * Math.pow(0.5, 0.5), within(1e-6));
        assertThat(((MatchScored) published.getFirst()).ageMinutes()).isEqualTo(180);
    }

    private void nearestWithMean(double mean) {
        // Five bullets spread symmetrically around the mean.
        List<NearBullet> nearest = DoubleStream.of(0.04, 0.02, 0, -0.02, -0.04)
                .mapToObj(d -> new NearBullet(UUID.randomUUID(), "bullet", mean + d))
                .toList();
        when(bullets.nearest(any(), any(), anyInt())).thenReturn(nearest);
    }

    private void rankerAnswers(double score) {
        when(ranker.score(any(), any(), any())).thenReturn(new RankerGateway.Score("global-v3", score));
    }

    private void llmAnswers(String content) {
        when(chat.complete(any())).thenReturn(new ChatGateway.Reply(content, "llama-3.3"));
    }

    @Test
    void aRecheckRecordsOnlyMatchesTheFiltersNowReject() {
        PostingSnapshot admin = Fixtures.posting("Administrative Assistant", "Cairo", null, "Fresh graduates.");

        assertThat(scorer.recheckEligibility(user, posting)).isFalse();
        assertThat(scorer.recheckEligibility(user, admin)).isTrue();

        verify(matches).upsert(argThat(m -> m.postingId().equals(admin.id()) && !m.eligible()));
        verify(matches, never()).upsert(argThat(m -> m.postingId().equals(posting.id())));
    }
}
