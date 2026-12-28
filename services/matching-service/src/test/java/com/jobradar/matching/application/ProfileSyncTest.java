package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.MatchStore.Previous;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.ProfileDirectory;
import com.jobradar.matching.application.port.ProfileDirectory.Bullet;
import com.jobradar.matching.application.port.ProfileDirectory.Profile;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.EligibilityFilter;
import com.jobradar.matching.domain.MatchingPreferences;
import com.jobradar.matching.domain.PostingSnapshot;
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

class ProfileSyncTest {

    private final ProfileDirectory directory = mock(ProfileDirectory.class);
    private final UserProfileStore users = mock(UserProfileStore.class);
    private final BulletStore bullets = mock(BulletStore.class);
    private final PostingStore postings = mock(PostingStore.class);
    private final MatchStore matches = mock(MatchStore.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final MatchScorer scorer = mock(MatchScorer.class);
    private final ProfileSync sync = new ProfileSync(directory, users, bullets, postings, matches, embeddings, scorer,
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
        verify(bullets, never()).upsert(any(), eq(unchanged.id()), any(), any(), any());
        verify(bullets, never()).upsert(any(), eq(unverified.id()), any(), any(), any());
        verify(bullets).deleteOthers(userId, List.of(unchanged.id(), added.id()));
        verify(embeddings).ensureBullets(userId);
    }

    @Test
    void everyOpenPostingInTheAgeWindowIsRescoredAndTheLlmAskedAgainWhenBulletsChanged() {
        givenProfile(List.of(added));
        var a = Fixtures.internship(Duration.ofHours(1));
        var b = Fixtures.internship(Duration.ofDays(2));
        when(postings.outlinesOpenSince(NOW.minus(Duration.ofDays(7)))).thenReturn(List.of(a, b));
        when(postings.findAll(List.of(a.id(), b.id()))).thenReturn(List.of(a, b));

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(embeddings).ensurePostings(List.of(a, b));
        verify(scorer).scoreForUser(argThat(u -> u.userId().equals(userId)), eq(List.of(a, b)), eq(Map.of()),
                argThat(o -> !o.reuseLlmVerdict()));
        verify(matches).expire(NOW);
        verify(users).markChecked(userId, EligibilityFilter.VERSION);
    }

    @Test
    void theTextOfAPostingItsOutlineRulesOutIsNotReadUnlessItIsOnTheUsersList() {
        givenProfile(List.of(added));
        var fits = Fixtures.internship(Duration.ofHours(1));
        var senior = Fixtures.posting("Senior Backend Engineer", "Cairo", null, null);
        var listed = Fixtures.posting("Lead Data Engineer", "Cairo", null, null);
        var unplaced = Fixtures.posting("Backend Intern", null, null, null);
        var previous = Map.of(listed.id(), new Previous(true, "WARM", 60.0, null, null, false));
        when(matches.previousByPosting(userId)).thenReturn(previous);
        when(postings.outlinesOpenSince(any())).thenReturn(List.of(fits, senior, listed, unplaced));

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(postings).findAll(List.of(fits.id(), listed.id(), unplaced.id()));
    }

    @Test
    void withoutTheUsersWordTheirLinesAreStoredButNeverEmbedded() {
        givenProfile(List.of(added), Fixtures.privateStudent());
        when(embeddings.hasPendingBullets(userId)).thenReturn(true);

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(bullets).upsert(userId, added.id(), added.text(), Hashing.sha256(added.text()), NOW);
        verify(embeddings, never()).ensureBullets(any());
        verify(scorer).linesChanged(userId);
    }

    @Test
    void whenOnlyPreferencesChangedTheLlmVerdictsAreKept() {
        givenProfile(List.of(unchanged));
        when(bullets.hashes(userId)).thenReturn(Map.of(unchanged.id(), Hashing.sha256(unchanged.text())));
        givenOneOpenPosting();

        sync.onProfileChanged(userId, Set.of(ProfileSection.PREFERENCES));

        verify(scorer).scoreForUser(any(), any(), any(), argThat(ScoreOptions::reuseLlmVerdict));
    }

    @Test
    void aDownEmbeddingServiceStillRescoresAndSaysWhy() {
        givenProfile(List.of(added));
        doThrow(new DownstreamException("llm-gateway", "unavailable", "503")).when(embeddings).ensureBullets(userId);
        doThrow(new DownstreamException("llm-gateway", "unavailable", "503")).when(embeddings).ensurePostings(any());
        givenOneOpenPosting();

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(scorer).scoreForUser(any(), any(), any(), argThat(o -> o.upstreamDegraded().equals(List.of("embedding:unavailable"))));
    }

    @Test
    void anUnknownProfileChangesNothing() {
        when(directory.find(userId)).thenReturn(Optional.empty());

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verifyNoInteractions(bullets, postings, matches, embeddings, scorer);
        verify(users, never()).upsert(any(), any());
    }

    @Test
    void anEventThatFindsNothingNewSinceTheLastSyncScoresNothing() {
        givenProfile(List.of(unchanged));
        when(bullets.hashes(userId)).thenReturn(Map.of(unchanged.id(), Hashing.sha256(unchanged.text())));
        when(users.findForUpdate(userId)).thenReturn(Optional.of(stored(Fixtures.student())));

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verifyNoInteractions(postings, scorer);
        verify(users, never()).upsert(any(), any());
    }

    @Test
    void aBulletWithoutItsVectorIsTriedAgainEvenWhenNothingElseIsNew() {
        givenProfile(List.of(unchanged));
        givenOneOpenPosting();
        when(bullets.hashes(userId)).thenReturn(Map.of(unchanged.id(), Hashing.sha256(unchanged.text())));
        when(embeddings.hasPendingBullets(userId)).thenReturn(true);
        when(users.findForUpdate(userId)).thenReturn(Optional.of(stored(Fixtures.student())));

        sync.onProfileChanged(userId, Set.of(ProfileSection.BULLETS));

        verify(embeddings).ensureBullets(userId);
        verify(scorer).scoreForUser(any(), any(), any(), any());
    }

    @Test
    void hidingACompanyTakesItsJobsOffTheListWithoutReadingAnyPostingsText() {
        givenProfile(List.of(unchanged), excluding("company:Acme"));
        when(bullets.hashes(userId)).thenReturn(Map.of(unchanged.id(), Hashing.sha256(unchanged.text())));
        when(users.findForUpdate(userId)).thenReturn(Optional.of(stored(Fixtures.student())));
        var hidden = Fixtures.internship(Duration.ofHours(1));
        var other = new PostingSnapshot(UUID.randomUUID(), "Backend Intern", "Beta", null, null, null, null, null, 0,
                "greenhouse", 0.9, null, null, NOW, null);
        var shown = List.of(match(hidden), match(other));
        when(matches.outlines(userId)).thenReturn(shown);

        sync.onProfileChanged(userId, Set.of(ProfileSection.PREFERENCES));

        verify(users).upsert(any(), eq(NOW));
        verify(scorer).recheckEligibility(any(), eq(shown.getFirst()));
        verifyNoMoreInteractions(scorer);
        verifyNoInteractions(postings);
    }

    @Test
    void takingAnExclusionBackScoresThePostingsAgain() {
        givenProfile(List.of(unchanged));
        when(bullets.hashes(userId)).thenReturn(Map.of(unchanged.id(), Hashing.sha256(unchanged.text())));
        when(users.findForUpdate(userId)).thenReturn(Optional.of(stored(excluding("company:Acme"))));
        givenOneOpenPosting();

        sync.onProfileChanged(userId, Set.of(ProfileSection.PREFERENCES));

        verify(scorer).scoreForUser(any(), any(), any(), any());
    }

    private static MatchingPreferences excluding(String word) {
        var s = Fixtures.student();
        return new MatchingPreferences(s.roles(), s.levels(), s.cities(), s.remote(), s.jobTypes(), s.maxPostingAgeDays(),
                List.of(word), s.titleKeywords(), s.maxYearsExperience(), s.timezone(), s.fields(), s.aiConsent());
    }

    private StoredMatch match(PostingSnapshot posting) {
        return new StoredMatch(MatchScorer.ineligible(userId, posting, "x", NOW), posting);
    }

    private UserMatchingProfile stored(MatchingPreferences preferences) {
        return new UserMatchingProfile(userId, preferences, List.of(), List.of("Acme"));
    }

    private void givenOneOpenPosting() {
        var posting = Fixtures.internship(Duration.ofHours(1));
        when(postings.outlinesOpenSince(any())).thenReturn(List.of(posting));
        when(postings.findAll(any())).thenReturn(List.of(posting));
    }

    private void givenProfile(List<Bullet> profileBullets) {
        givenProfile(profileBullets, Fixtures.student());
    }

    private void givenProfile(List<Bullet> profileBullets, MatchingPreferences preferences) {
        when(directory.find(userId)).thenReturn(Optional.of(new Profile(userId, preferences, profileBullets,
                List.of(), List.of("Acme"))));
    }
}
