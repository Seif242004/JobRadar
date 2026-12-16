package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.ProfileDirectory;
import com.jobradar.matching.application.port.ProfileDirectory.Bullet;
import com.jobradar.matching.application.port.ProfileDirectory.Profile;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ProfileSyncTest {

    private final ProfileDirectory directory = mock(ProfileDirectory.class);
    private final UserProfileStore users = mock(UserProfileStore.class);
    private final BulletStore bullets = mock(BulletStore.class);
    private final PostingStore postings = mock(PostingStore.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final MatchScorer scorer = mock(MatchScorer.class);
    private final ProfileSync sync = new ProfileSync(directory, users, bullets, postings, embeddings, scorer,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID userId = UUID.randomUUID();
    private final Bullet unchanged = new Bullet(UUID.randomUUID(), "Built a Spring Boot API", List.of("java"));
    private final Bullet added = new Bullet(UUID.randomUUID(), "Trained a CNN in PyTorch", List.of());
    private final Bullet unverified = new Bullet(UUID.randomUUID(), "Led a team of 40", List.of("VERIFY"));

    @Test
    void theSnapshotIsRefreshedOnlyChangedBulletsAreStoredAgainAndUnverifiedOnesAreDropped() {
        givenProfile(List.of(unchanged, added, unverified));
        when(bullets.hashes(userId)).thenReturn(Map.of(unchanged.id(), Hashing.sha256(unchanged.text())));

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(users).upsert(argThat(p -> p.userId().equals(userId) && p.preferences().equals(Fixtures.student())), eq(NOW));
        verify(bullets).upsert(userId, added.id(), added.text(), Hashing.sha256(added.text()), NOW);
        verify(bullets).upsert(userId, unchanged.id(), unchanged.text(), Hashing.sha256(unchanged.text()), NOW);
        verify(bullets, never()).upsert(any(), eq(unverified.id()), any(), any(), any());
        verify(bullets).deleteOthers(userId, List.of(unchanged.id(), added.id()));
        verify(embeddings).ensureBullets(userId);
    }

    @Test
    void everyOpenPostingInTheAgeWindowIsRescoredAndTheLlmAskedAgainWhenBulletsChanged() {
        givenProfile(List.of(added));
        var a = Fixtures.internship(Duration.ofHours(1));
        var b = Fixtures.internship(Duration.ofDays(2));
        when(postings.findOpenSince(NOW.minus(Duration.ofDays(7)))).thenReturn(List.of(a, b));

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(embeddings).ensurePostings(List.of(a, b));
        var options = ArgumentCaptor.forClass(ScoreOptions.class);
        verify(scorer, times(2)).score(any(UserMatchingProfile.class), any(), options.capture());
        assertThat(options.getAllValues()).allSatisfy(o -> assertThat(o.reuseLlmVerdict()).isFalse());
    }

    @Test
    void whenOnlyPreferencesChangedTheLlmVerdictsAreKept() {
        givenProfile(List.of(unchanged));
        when(bullets.hashes(userId)).thenReturn(Map.of(unchanged.id(), Hashing.sha256(unchanged.text())));
        when(postings.findOpenSince(any())).thenReturn(List.of(Fixtures.internship(Duration.ofHours(1))));

        sync.onProfileChanged(userId, Set.of(ProfileSection.PREFERENCES));

        verify(scorer).score(any(), any(), argThat(ScoreOptions::reuseLlmVerdict));
    }

    @Test
    void aDownEmbeddingServiceStillRescoresAndSaysWhy() {
        givenProfile(List.of(added));
        doThrow(new DownstreamException("llm-gateway", "unavailable", "503")).when(embeddings).ensureBullets(userId);
        doThrow(new DownstreamException("llm-gateway", "unavailable", "503")).when(embeddings).ensurePostings(any());
        when(postings.findOpenSince(any())).thenReturn(List.of(Fixtures.internship(Duration.ofHours(1))));

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(scorer).score(any(), any(), argThat(o -> o.upstreamDegraded().equals(List.of("embedding:unavailable"))));
    }

    @Test
    void anUnknownProfileChangesNothing() {
        when(directory.find(userId)).thenReturn(Optional.empty());

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verifyNoInteractions(users, bullets, postings, embeddings, scorer);
    }

    private void givenProfile(List<Bullet> profileBullets) {
        when(directory.find(userId)).thenReturn(Optional.of(new Profile(userId, Fixtures.student(), profileBullets,
                List.of(), List.of("Acme"))));
    }
}
