package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.PostingCatalog;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PostingIndexerTest {

    private final PostingCatalog catalog = mock(PostingCatalog.class);
    private final PostingStore postings = mock(PostingStore.class);
    private final UserProfileStore users = mock(UserProfileStore.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final MatchScorer scorer = mock(MatchScorer.class);
    private final PostingIndexer indexer = new PostingIndexer(catalog, postings, users, embeddings, scorer,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final UserMatchingProfile alice = new UserMatchingProfile(UUID.randomUUID(), Fixtures.student(), List.of(), List.of());
    private final UserMatchingProfile bob = new UserMatchingProfile(UUID.randomUUID(), Fixtures.student(), List.of(), List.of());

    @Test
    void aNewPostingIsStoredEmbeddedAndScoredForEveryUser() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofMinutes(5));
        when(catalog.find(posting.id())).thenReturn(Optional.of(posting));
        when(users.findAll()).thenReturn(List.of(alice, bob));

        indexer.onIngested(event(posting));

        verify(postings).upsert(posting, Hashing.sha256(posting.modelText()), NOW);
        verify(embeddings).ensurePosting(posting);
        verify(embeddings).ensureEveryonesBullets();
        verify(scorer).scoreForUsers(List.of(alice, bob), posting, ScoreOptions.FRESH);
    }

    @Test
    void whenIngestionIsDownThePostingIsScoredFromTheEventAndSaysSo() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofMinutes(5));
        when(catalog.find(posting.id())).thenThrow(new DownstreamException("ingestion-service", "unavailable", "503"));
        when(users.findAll()).thenReturn(List.of(alice));

        indexer.onIngested(event(posting));

        var stored = ArgumentCaptor.forClass(PostingSnapshot.class);
        verify(scorer).scoreForUsers(eq(List.of(alice)), stored.capture(),
                argThat(o -> o.upstreamDegraded().equals(List.of("ingestion:unavailable"))));
        assertThat(stored.getValue().title()).isEqualTo(posting.title());
        assertThat(stored.getValue().remotePolicy()).isEqualTo("HYBRID");
        assertThat(stored.getValue().description()).isNull();
    }

    @Test
    void aPostingIngestionNoLongerKnowsIsDropped() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofMinutes(5));
        when(catalog.find(posting.id())).thenReturn(Optional.empty());

        indexer.onIngested(event(posting));

        verifyNoInteractions(postings, embeddings, scorer);
    }

    @Test
    void aClosedPostingIsStoredButNotScored() {
        PostingSnapshot open = Fixtures.internship(Duration.ofHours(3));
        PostingSnapshot closed = new PostingSnapshot(open.id(), open.title(), open.companyName(), open.location(),
                open.remotePolicy(), null, null, open.description(), open.descriptionLength(), open.source(),
                open.trustScore(), null, open.postedAt(), open.firstSeenAt(), NOW);
        when(catalog.find(open.id())).thenReturn(Optional.of(closed));

        indexer.onUpdated(open.id());

        verify(postings).upsert(any(), any(), eq(NOW));
        verifyNoInteractions(embeddings, scorer);
    }

    @Test
    void anUpdateThatLeavesTheTextAloneKeepsTheLlmVerdicts() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofHours(3));
        when(catalog.find(posting.id())).thenReturn(Optional.of(posting));
        when(postings.contentHash(posting.id())).thenReturn(Optional.of(Hashing.sha256(posting.modelText())));
        when(users.findAll()).thenReturn(List.of(alice));

        indexer.onUpdated(posting.id());

        verify(scorer).scoreForUsers(eq(List.of(alice)), any(), argThat(ScoreOptions::reuseLlmVerdict));
    }

    @Test
    void aFailedEmbeddingStillScoresAndIsReported() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofHours(3));
        when(catalog.find(posting.id())).thenReturn(Optional.of(posting));
        when(users.findAll()).thenReturn(List.of(alice));
        doThrow(new DownstreamException("llm-gateway", "budget-exhausted", "429")).when(embeddings).ensurePosting(any());

        indexer.onUpdated(posting.id());

        verify(scorer).scoreForUsers(eq(List.of(alice)), any(),
                argThat(o -> o.upstreamDegraded().equals(List.of("embedding:budget-exhausted"))));
    }

    @Test
    void onlyTheStartOfALongDescriptionIsStoredButItsFullLengthIsKept() {
        PostingSnapshot posting = Fixtures.posting("Backend Intern", "Cairo, Egypt", "HYBRID", "x".repeat(10_000));

        PostingSnapshot stored = PostingIndexer.truncated(posting);

        assertThat(stored.description()).hasSize(PostingSnapshot.MAX_TEXT_CHARS);
        assertThat(stored.descriptionLength()).isEqualTo(10_000);
    }

    @Test
    void closingAPostingOnlyMarksIt() {
        UUID id = UUID.randomUUID();

        indexer.onClosed(id, NOW);

        verify(postings).markClosed(id, NOW);
        verify(postings, never()).upsert(any(), any(), any());
        verifyNoInteractions(scorer);
    }

    private static PostingIngested event(PostingSnapshot p) {
        return new PostingIngested(p.id(), p.source(), p.companyName(), p.title(), p.location(), RemotePolicy.HYBRID,
                p.postedAt(), p.firstSeenAt(), Freshness.HOT);
    }
}
