package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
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
import com.jobradar.matching.application.port.MatchStore.Previous;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.RankerGateway;
import com.jobradar.matching.domain.HeuristicRanker;
import com.jobradar.matching.domain.MatchingPreferences;
import com.jobradar.matching.domain.NearBullet;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.Track;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    private List<NearBullet> nearest = List.of();

    @BeforeEach
    void setUp() {
        var properties = Fixtures.properties();
        var reranker = new LlmReranker(chat, properties, JsonMapper.builder().build());
        scorer = new MatchScorer(bullets, new CvLines(bullets, Clock.fixed(NOW, ZoneOffset.UTC)), matches, ranker, reranker, new MatchRecorder(matches, events), properties,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void allThreeSignalsAreBlendedAndTheMatchAndItsEventAreRecorded() {
        nearestWithMean(0.62); // embedding fit 80
        rankerAnswers(0.6);
        llmAnswers("{\"fit\": 90, \"reason\": \"Spring Boot internship matches the Acme bullets.\"}");

        ScoredMatch scored = score(posting, null);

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
    void withoutTheUsersWordNoLineGoesToTheAiAndSharedWordsGiveTheFit() {
        var quiet = new UserMatchingProfile(user.userId(), Fixtures.privateStudent(), List.of(backend), List.of());
        when(bullets.lines(quiet.userId())).thenReturn(List.of(
                new BulletStore.PendingBullet(UUID.randomUUID(), "Tools: Spring Boot, Java, PostgreSQL"),
                new BulletStore.PendingBullet(UUID.randomUUID(), "Wrote a Java API with Spring tests"),
                new BulletStore.PendingBullet(UUID.randomUUID(), "Languages: Java, SQL")));
        var job = Fixtures.posting("Java Backend Intern", "Cairo", null, "Spring Boot, Java and SQL. Students welcome.");
        rankerAnswers(0.6);

        scorer.scoreForUsers(List.of(quiet), job, ScoreOptions.FRESH);
        scorer.scoreForUser(quiet, List.of(job), Map.of(), ScoreOptions.FRESH);

        verifyNoInteractions(chat);
        verify(matches, times(2)).upsert(argThat(m -> m.embeddingFit() != null && m.embeddingFit() > 55
                && m.llmFit() == null && m.explanation().reason().startsWith("Close to 3 lines")));
        // Read once for both runs.
        verify(bullets, times(1)).lines(quiet.userId());
        scorer.linesChanged(quiet.userId());
        scorer.scoreForUser(quiet, List.of(job), Map.of(), ScoreOptions.FRESH);
        verify(bullets, times(2)).lines(quiet.userId());
    }

    @Test
    void theRankerSeesTheFeaturesWithoutAnLlmFit() {
        nearestWithMean(0.62);
        rankerAnswers(0.6);
        llmAnswers("{\"fit\": 90, \"reason\": \"ok\"}");

        score(posting, null);

        verify(ranker).score(eq(user.userId()), eq(posting.id()),
                org.mockito.ArgumentMatchers.argThat(features -> features.containsKey("llmFit") && features.get("llmFit") == null));
    }

    @Test
    void anIneligiblePostingCostsNoModelCallAndLeavesNothingBehind() {
        PostingSnapshot senior = Fixtures.posting("Senior Backend Engineer", "Cairo", null, "Fresh graduates.");

        ScoredMatch scored = score(senior, null);

        assertThat(scored.band()).isEqualTo(Band.INELIGIBLE);
        assertThat(scored.record().eligible()).isFalse();
        assertThat(scored.record().ineligibleReason()).isEqualTo("Senior role for an entry-level profile");
        verifyNoInteractions(bullets, ranker, chat, matches);
        assertThat(published).isEmpty();
    }

    @Test
    void aMatchThatIsNoLongerEligibleIsRemovedAndAnnounced() {
        PostingSnapshot senior = Fixtures.posting("Senior Backend Engineer", "Cairo", null, "Fresh graduates.");

        score(senior, new Previous(true, "WARM", 70.0, null, null, false));

        verify(matches).delete(user.userId(), senior.id());
        verify(matches, never()).upsert(any());
        assertThat(published).singleElement().isInstanceOfSatisfying(MatchScored.class, e -> {
            assertThat(e.eligible()).isFalse();
            assertThat(e.band()).isEqualTo(Band.INELIGIBLE);
            assertThat(e.fitScore()).isNull();
        });
    }

    @Test
    void aMatchTheUserActedOnIsKeptAsIneligible() {
        PostingSnapshot senior = Fixtures.posting("Senior Backend Engineer", "Cairo", null, "Fresh graduates.");

        score(senior, new Previous(true, "BACKLOG", 70.0, null, null, true));

        verify(matches).upsert(argThat(m -> m.postingId().equals(senior.id()) && !m.eligible()));
        verify(matches, never()).delete(any(), any());
        assertThat(published).isEmpty();
    }

    @Test
    void onlyNewsIsAnnounced() {
        assertThat(MatchScorer.isNews(null, Band.HOT, 90.0)).isTrue();
        assertThat(MatchScorer.isNews(null, Band.WARM, null)).isTrue();
        assertThat(MatchScorer.isNews(null, Band.BACKLOG, 90.0)).isFalse();
        Previous warm = new Previous(true, "WARM", 70.0, null, null, false);
        assertThat(MatchScorer.isNews(warm, Band.WARM, 70.4)).isFalse();
        assertThat(MatchScorer.isNews(warm, Band.WARM, 86.0)).isTrue();
        assertThat(MatchScorer.isNews(warm, Band.WARM, null)).isTrue();
        assertThat(MatchScorer.isNews(warm, Band.BACKLOG, 70.0)).isTrue();
        assertThat(MatchScorer.isNews(new Previous(true, "BACKLOG", 70.0, null, null, false), Band.BACKLOG, 90.0)).isFalse();
        assertThat(MatchScorer.isNews(new Previous(false, "INELIGIBLE", null, null, null, true), Band.WARM, 70.0)).isTrue();
    }

    @Test
    void onlyUsersThePostingSuitsAreScoredAndTheirBulletsComeInOneQuery() {
        var elsewhere = new UserMatchingProfile(UUID.randomUUID(), new MatchingPreferences(List.of(), List.of("SENIOR"),
                List.of(), List.of(), List.of(), 7, List.of(), List.of("designer"), 0, null), List.of(), List.of());
        var before = new UserMatchingProfile(UUID.randomUUID(), elsewhere.preferences(), List.of(), List.of());
        when(matches.previousByUser(posting.id()))
                .thenReturn(Map.of(before.userId(), new Previous(true, "WARM", 60.0, null, null, false)));
        nearestWithMean(0.50);
        when(bullets.nearestByUser(List.of(user.userId()), posting.id(), 5)).thenReturn(Map.of(user.userId(), nearest));
        rankerAnswers(0.4);

        int scored = scorer.scoreForUsers(List.of(user, elsewhere, before), posting, ScoreOptions.FRESH);

        assertThat(scored).isEqualTo(2); // the match, and the one taken off the list
        verify(matches).upsert(argThat(m -> m.userId().equals(user.userId()) && Math.abs(m.embeddingFit() - 50.0) < 1e-6));
        verify(matches).delete(before.userId(), posting.id());
        verify(matches, never()).delete(elsewhere.userId(), posting.id());
    }

    @Test
    void withoutTheRankerItsHeuristicStandsInAndTheExplanationSaysSo() {
        nearestWithMean(0.62);
        when(ranker.score(any(), any(), any())).thenThrow(new DownstreamException("ranker-service", "unavailable", "down"));
        llmAnswers("{\"fit\": 90, \"reason\": \"ok\"}");

        MatchRecord m = score(posting, null).record();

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

        MatchRecord m = score(posting, null).record();

        assertThat(m.llmFit()).isNull();
        assertThat(m.fitScore()).isCloseTo((0.4 * 80 + 0.2 * 60) / 0.6, within(1e-6));
        assertThat(m.explanation().degraded()).containsExactly("llm:budget-exhausted");
        assertThat(m.explanation().reason()).isEqualTo("Close to 5 lines in your CV");
        verify(chat, times(1)).complete(any());
    }

    @Test
    void withNeitherRankerNorLlmTheEmbeddingAndTheHeuristicMakeTheFit() {
        nearestWithMean(0.62);
        when(ranker.score(any(), any(), any())).thenThrow(new DownstreamException("ranker-service", "unavailable", "down"));
        when(chat.complete(any())).thenThrow(new DownstreamException("llm-gateway", "unavailable", "503"));

        MatchRecord m = score(posting, null).record();

        assertThat(m.fitScore()).isCloseTo((0.4 * 80 + 0.2 * m.rankerScore()) / 0.6, within(1e-6));
        assertThat(m.explanation().degraded()).containsExactly("ranker:unavailable", "llm:unavailable");
    }

    @Test
    void postingsBelowFit55AreNotSentToTheLlm() {
        nearestWithMean(0.50); // embedding fit 50
        rankerAnswers(0.4);

        MatchRecord m = score(posting, null).record();

        verifyNoInteractions(chat);
        assertThat(m.llmFit()).isNull();
        assertThat(m.explanation().degraded()).isEmpty();
        assertThat(m.fitScore()).isCloseTo((0.4 * 50 + 0.2 * 40) / 0.6, within(1e-6));
    }

    @Test
    void withoutEmbeddingsOrRankerThereIsNoFitAndFreshnessAloneDecides() {
        when(ranker.score(any(), any(), any())).thenThrow(new DownstreamException("ranker-service", "unavailable", "down"));

        ScoredMatch scored = scorer.score(user, posting, new ScoreOptions(false, List.of("embedding:unavailable")), null, nearest);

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
        Previous previous = new Previous(true, "HOT", 74.0, 70.0, "Earlier verdict", false);

        MatchRecord m = scorer.score(user, posting, new ScoreOptions(true, List.of()), previous, nearest).record();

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

        ScoredMatch scored = score(threeHoursOld, null);

        assertThat(scored.band()).isEqualTo(Band.WARM);
        assertThat(scored.priority()).isCloseTo(80 * Math.pow(0.5, 0.5), within(1e-6));
        assertThat(((MatchScored) published.getFirst()).ageMinutes()).isEqualTo(180);
    }

    private void nearestWithMean(double mean) {
        // Five bullets spread symmetrically around the mean.
        nearest = DoubleStream.of(0.04, 0.02, 0, -0.02, -0.04)
                .mapToObj(d -> new NearBullet(UUID.randomUUID(), "bullet", mean + d))
                .toList();
    }

    private void rankerAnswers(double score) {
        when(ranker.score(any(), any(), any())).thenReturn(new RankerGateway.Score("global-v3", score));
    }

    private void llmAnswers(String content) {
        when(chat.complete(any())).thenReturn(new ChatGateway.Reply(content, "llama-3.3"));
    }

    @Test
    void aRecheckRemovesOnlyMatchesTheFiltersNowReject() {
        PostingSnapshot admin = Fixtures.posting("Administrative Assistant", "Cairo", null, "Fresh graduates.");

        assertThat(scorer.recheckEligibility(user, shown(posting))).isFalse();
        assertThat(scorer.recheckEligibility(user, shown(admin))).isTrue();

        verify(matches).delete(user.userId(), admin.id());
        verify(matches, never()).delete(user.userId(), posting.id());
    }

    private StoredMatch shown(PostingSnapshot p) {
        return new StoredMatch(new MatchRecord(user.userId(), p.id(), true, null, 80.0, 60.0, null, null, 74.0, null, null,
                null, List.of(), 0, "WARM", NOW, null, null), p);
    }

    private ScoredMatch score(PostingSnapshot p, Previous previous) {
        return scorer.score(user, p, ScoreOptions.FRESH, previous, nearest);
    }
}
