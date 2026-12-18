package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.EmbeddingGateway;
import com.jobradar.matching.application.port.EmbeddingGateway.Embeddings;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EmbeddingServiceTest {

    private final EmbeddingGateway gateway = mock(EmbeddingGateway.class);
    private final PostingStore postings = mock(PostingStore.class);
    private final BulletStore bullets = mock(BulletStore.class);
    private final EmbeddingService service = new EmbeddingService(gateway, postings, bullets,
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final PostingSnapshot posting = Fixtures.internship(Duration.ofMinutes(5));

    private static Embeddings mock1() {
        return new Embeddings("mock-embed", List.of(new float[] {1f}), true);
    }

    private static Embeddings real1(String model) {
        return new Embeddings(model, List.of(new float[] {1f}), false);
    }

    @Test
    void withOnlyTheMockAStoredMockVectorIsKept() {
        when(postings.embeddingModel(posting.id())).thenReturn(Optional.of("mock-embed"));

        assertThat(service.ensurePosting(posting)).isEmpty();
        verify(gateway, never()).embed(anyList(), any());
    }

    @Test
    void onceARealModelAnswersMockVectorsAreEmbeddedAgain() {
        when(gateway.embed(anyList(), any())).thenReturn(real1("nvidia/nemotron-embed"));
        assertThat(service.currentModel()).contains("nvidia/nemotron-embed");
        when(postings.embeddingModel(posting.id())).thenReturn(Optional.of("mock-embed"));

        assertThat(service.ensurePosting(posting)).contains("nvidia/nemotron-embed");
        verify(postings).saveEmbedding(eq(posting.id()), any(), eq("nvidia/nemotron-embed"), eq(NOW));
    }

    @Test
    void aMockReplyIsRefusedOnceARealModelIsInUse() {
        when(gateway.embed(anyList(), any())).thenReturn(real1("nvidia/nemotron-embed"));
        service.currentModel();
        when(gateway.embed(anyList(), any())).thenReturn(mock1());
        when(postings.embeddingModel(posting.id())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.ensurePosting(posting))
                .isInstanceOf(DownstreamException.class)
                .extracting(e -> ((DownstreamException) e).reason())
                .isEqualTo(DownstreamException.UNAVAILABLE);
        verify(postings, never()).saveEmbedding(any(), any(), any(), any());
    }

    @Test
    void anotherRealModelIsRefusedToo() {
        when(gateway.embed(anyList(), any())).thenReturn(real1("model-a"));
        service.currentModel();
        when(gateway.embed(anyList(), any())).thenReturn(real1("model-b"));

        assertThatThrownBy(() -> service.embedQuery("java", UUID.randomUUID()))
                .isInstanceOf(DownstreamException.class);
    }

    @Test
    void theProbeRunsAtMostEveryTenMinutesWhileOnlyTheMockAnswers() {
        when(gateway.embed(anyList(), any())).thenReturn(mock1());

        assertThat(service.currentModel()).isEmpty();
        assertThat(service.currentModel()).isEmpty();
        verify(gateway, org.mockito.Mockito.times(1)).embed(anyList(), isNull());
    }

    @Test
    void bulletsOfAnotherModelArePendingOnceARealModelIsKnown() {
        UUID user = UUID.randomUUID();
        when(gateway.embed(anyList(), any())).thenReturn(real1("nvidia/nemotron-embed"));

        service.ensureBullets(user);

        verify(bullets).pending(user, "nvidia/nemotron-embed");
    }

    @Test
    void withoutAKeyOnlyBulletsWithNoVectorArePending() {
        UUID user = UUID.randomUUID();
        when(gateway.embed(anyList(), any())).thenReturn(mock1());

        service.ensureBullets(user);

        verify(bullets).pending(user, null);
    }
}
