package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.MatchExplanation.BulletRef;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.MatchFilters;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.Position;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.BandWindow;
import com.jobradar.matching.domain.Bands;
import com.jobradar.matching.domain.BlendWeights;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Band and priority are computed when read, from the clock; nothing time-dependent is stored. */
class MatchQueriesTest {

    private final MatchStore matches = mock(MatchStore.class);
    private final PostingStore postings = mock(PostingStore.class);
    private final BulletStore bullets = mock(BulletStore.class);
    private final UserProfileStore users = mock(UserProfileStore.class);
    private final UUID userId = UUID.randomUUID();

    private MatchQueries at(Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        return new MatchQueries(matches, new MatchLookup(matches, postings, users, clock), bullets, users, clock);
    }

    @Test
    void theSameStoredMatchIsHotNowWarmLaterAndItsPriorityKeepsDecaying() {
        StoredMatch stored = stored(Fixtures.internship(Duration.ofHours(1)), 85.0);
        when(matches.find(userId, stored.posting().id())).thenReturn(Optional.of(stored));

        MatchView now = at(NOW).detail(userId, stored.posting().id());
        MatchView later = at(NOW.plus(Duration.ofHours(6))).detail(userId, stored.posting().id());
        MatchView nextWeek = at(NOW.plus(Duration.ofDays(7))).detail(userId, stored.posting().id());

        assertThat(now.band()).isEqualTo(Band.HOT);
        assertThat(now.ageMinutes()).isEqualTo(60);
        assertThat(now.priority()).isCloseTo(85 * Math.pow(0.5, 1.0 / 6), within(1e-9));
        assertThat(later.band()).isEqualTo(Band.WARM);
        assertThat(later.priority()).isCloseTo(now.priority() / 2, within(1e-9));
        assertThat(nextWeek.band()).isEqualTo(Band.BACKLOG);
    }

    @Test
    void anIneligibleMatchReadsAsIneligibleWithZeroPriority() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofMinutes(5));
        MatchRecord record = new MatchRecord(userId, posting.id(), false, "Outside Egypt and not remote", null, null, null,
                null, null, null, MatchExplanation.ineligible("Outside Egypt and not remote"), null, List.of(), 0,
                "INELIGIBLE", NOW, null, null);
        when(matches.find(userId, posting.id())).thenReturn(Optional.of(new StoredMatch(record, posting)));

        MatchView view = at(NOW).detail(userId, posting.id());

        assertThat(view.band()).isEqualTo(Band.INELIGIBLE);
        assertThat(view.priority()).isZero();
    }

    @Test
    void aPostingTheFiltersTurnDownSaysWhyThoughNothingIsStored() {
        PostingSnapshot abroad = Fixtures.posting("Backend Intern", "Lisbon, Portugal", "ONSITE", "Interns welcome.");
        when(users.find(userId)).thenReturn(Optional.of(new UserMatchingProfile(userId, Fixtures.student(), List.of(), List.of())));
        when(postings.find(abroad.id())).thenReturn(Optional.of(abroad));

        MatchView view = at(NOW).detail(userId, abroad.id());

        assertThat(view.band()).isEqualTo(Band.INELIGIBLE);
        assertThat(view.stored().match().ineligibleReason()).isEqualTo("Outside Egypt and not remote");
        assertThat(view.stored().posting()).isEqualTo(abroad);
    }

    @Test
    void aPostingThatSuitsTheUserButIsNotScoredYetIsNotFound() {
        PostingSnapshot fresh = Fixtures.internship(Duration.ofMinutes(1));
        when(users.find(userId)).thenReturn(Optional.of(new UserMatchingProfile(userId, Fixtures.student(), List.of(), List.of())));
        when(postings.find(fresh.id())).thenReturn(Optional.of(fresh));

        assertThatThrownBy(() -> at(NOW).detail(userId, fresh.id())).isInstanceOf(ApiException.class);
    }

    @Test
    void theDetailResolvesTheBestBulletsTexts() {
        UUID kept = UUID.randomUUID();
        UUID deleted = UUID.randomUUID();
        StoredMatch stored = stored(Fixtures.internship(Duration.ofHours(1)), 85.0,
                List.of(new BulletRef(kept, 0.66), new BulletRef(deleted, 0.61)));
        when(matches.find(userId, stored.posting().id())).thenReturn(Optional.of(stored));
        when(bullets.texts(eq(userId), any())).thenReturn(Map.of(kept, "Built a Spring Boot API"));

        MatchView view = at(NOW).detail(userId, stored.posting().id());

        assertThat(view.bestBullets()).singleElement()
                .isEqualTo(new MatchView.BulletView(kept, "Built a Spring Boot API", 0.66));
    }

    @Test
    void anUnknownMatchIsNotFound() {
        assertThatThrownBy(() -> at(NOW).detail(userId, UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void aFullPageCarriesACursorThatResumesAfterItsLastRow() {
        List<StoredMatch> rows = List.of(stored(Fixtures.internship(Duration.ofMinutes(10)), 90.0),
                stored(Fixtures.internship(Duration.ofMinutes(20)), 85.0),
                stored(Fixtures.internship(Duration.ofMinutes(30)), 80.0));
        when(matches.list(eq(userId), eq(MatchFilters.of(Band.HOT, null)), any(), isNull(), eq(3))).thenReturn(rows);

        var page = at(NOW).list(userId, Band.HOT, null, null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.nextCursor()).isNotNull();

        at(NOW).list(userId, Band.HOT, null, page.nextCursor(), 2);
        MatchRecord last = rows.get(1).match();
        verify(matches).list(eq(userId), eq(MatchFilters.of(Band.HOT, null)), eq(BandWindow.at(NOW)),
                eq(new Position(last.rankKey(), last.postingId())), eq(3));
    }

    @Test
    void theLastPageHasNoCursor() {
        when(matches.list(any(), any(), any(), any(), anyInt()))
                .thenReturn(List.of(stored(Fixtures.internship(Duration.ofMinutes(10)), 90.0)));

        assertThat(at(NOW).list(userId, null, null, null, 20).nextCursor()).isNull();
    }

    @Test
    void aForgedCursorOrTheIneligibleBandIsABadRequest() {
        assertThatThrownBy(() -> at(NOW).list(userId, null, null, "bm9wZQ", 20))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> at(NOW).list(userId, Band.INELIGIBLE, null, null, 20))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void todayStartsAtMidnightInTheUsersTimeZone() {
        when(users.find(userId)).thenReturn(Optional.of(new UserMatchingProfile(userId, Fixtures.student(), List.of(), List.of())));
        when(matches.counts(eq(userId), any(), any())).thenReturn(new MatchStore.Counts(
                Map.of(Band.HOT, 2L, Band.WARM, 5L, Band.BACKLOG, 1L), Map.of(FitLevel.TOP, 3L), 1, 8, 4, 2));

        var stats = at(NOW).stats(userId);

        // 12:00 UTC on 10 November is 14:00 in Cairo (UTC+2), so Cairo's day began at 22:00 UTC the day before.
        verify(matches).counts(userId, BandWindow.at(NOW), Instant.parse("2026-11-09T22:00:00Z"));
        assertThat(stats.perBand()).containsEntry(Band.HOT, 2L).containsEntry(Band.DEADLINE, 0L);
        assertThat(stats.total()).isEqualTo(8);
        assertThat(stats.newHotToday()).isEqualTo(1);
        assertThat(stats.saved()).isEqualTo(4);
        assertThat(stats.hidden()).isEqualTo(2);
        assertThat(stats.perFit()).containsEntry(FitLevel.TOP, 3L).containsEntry(FitLevel.POSSIBLE, 0L);
    }

    private StoredMatch stored(PostingSnapshot posting, double fit) {
        return stored(posting, fit, List.of());
    }

    private StoredMatch stored(PostingSnapshot posting, double fit, List<BulletRef> best) {
        var explanation = new MatchExplanation("In Egypt, internship", new BlendWeights(1, 0, 0),
                new BlendWeights(0.4, 0.2, 0.4), List.of(), best, "Embedding match with 5 profile bullets");
        MatchRecord record = new MatchRecord(userId, posting.id(), true, null, fit, null, null, null, fit, Map.of(),
                explanation, null, best.stream().map(BulletRef::bulletId).toList(),
                Bands.rankKey(fit, posting.reference()), "HOT", NOW, null, null);
        return new StoredMatch(record, posting);
    }
}
