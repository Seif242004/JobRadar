package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.SavedJobClosing;
import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.PendingBatchStore;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.domain.AlertOutcome;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.notification.domain.NotificationPreference;
import com.jobradar.notification.domain.PostingInfo;
import com.jobradar.notification.domain.PreferenceChanges;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionOperations;

/** The consumer logic that correlates match.scored and cv.tailored, in either order, into one alert. */
class MatchAlertServiceTest {

    static final UUID USER = UUID.randomUUID();
    static final UUID POSTING = UUID.randomUUID();

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final InMemoryAlertCandidates candidates = new InMemoryAlertCandidates();
    final PendingBatchStore batches = mock(PendingBatchStore.class);
    final PreferencesService preferences = mock(PreferencesService.class);
    final PostingLookup postings = mock(PostingLookup.class);
    final Notifier notifier = mock(Notifier.class);
    final IdempotentConsumer idempotency = mock(IdempotentConsumer.class);
    MatchAlertService service;

    @BeforeEach
    void setUp() {
        given(idempotency.firstDelivery(any())).willReturn(true);
        given(preferences.getOrCreate(eq(USER), any()))
                .willReturn(NotificationPreference.defaults(USER, null, clock.instant()));
        given(postings.find(POSTING)).willReturn(Optional.of(new PostingInfo(POSTING, "Backend Intern", "Acme", null)));
        given(notifier.notify(any(), any())).willReturn(Optional.of(UUID.randomUUID()));
        service = new MatchAlertService(candidates, batches, preferences, postings, notifier, idempotency,
                TransactionOperations.withoutTransaction(), NotificationSettings.defaults(), clock);
    }

    @Test
    void scoreThenCvBecomesOneApplyNow() {
        service.onMatchScored(UUID.randomUUID(), clock.instant(), scored(Band.HOT, 91.0, 3));
        then(notifier).should(never()).notify(any(), any());

        clock.advance(Duration.ofMinutes(2));
        service.onCvTailored(UUID.randomUUID(), tailored());

        NotificationDraft draft = sentDraft();
        assertThat(draft.kind()).isEqualTo(NotificationKind.APPLY_NOW);
        assertThat(draft.title()).isEqualTo("Apply now: Backend Intern at Acme");
        assertThat(draft.body()).contains("posted 5 minutes ago");
        assertThat(outcome()).isEqualTo(AlertOutcome.APPLY_NOW);
    }

    @Test
    void cvThenScoreBecomesOneApplyNow() {
        service.onCvTailored(UUID.randomUUID(), tailored());
        then(notifier).should(never()).notify(any(), any());

        service.onMatchScored(UUID.randomUUID(), clock.instant(), scored(Band.HOT, 88.0, 1));

        assertThat(sentDraft().kind()).isEqualTo(NotificationKind.APPLY_NOW);
    }

    @Test
    void withoutACvTheStrongMatchFallsBackToAHotPushAfterTheWait() {
        service.onMatchScored(UUID.randomUUID(), clock.instant(), scored(Band.HOT, 90.0, 0));

        clock.advance(Duration.ofMinutes(14));
        service.recheckDue();
        then(notifier).should(never()).notify(any(), any());

        clock.advance(Duration.ofMinutes(1));
        service.recheckDue();

        assertThat(sentDraft().kind()).isEqualTo(NotificationKind.MATCH);
        assertThat(outcome()).isEqualTo(AlertOutcome.HOT_PUSH);

        // A CV that arrives after the push changes nothing: one push per posting.
        service.onCvTailored(UUID.randomUUID(), tailored());
        then(notifier).should().notify(any(), any());
    }

    @Test
    void aWeakerHotMatchIsPushedAtOnce() {
        service.onMatchScored(UUID.randomUUID(), clock.instant(), scored(Band.HOT, 72.0, 10));

        assertThat(sentDraft().kind()).isEqualTo(NotificationKind.MATCH);
    }

    @Test
    void theEventTimeAgesThePosting() {
        // Matching scored it 10 minutes ago when it was 55 minutes old: it is 65 minutes old now.
        service.onCvTailored(UUID.randomUUID(), tailored());
        service.onMatchScored(UUID.randomUUID(), clock.instant().minus(Duration.ofMinutes(10)),
                scored(Band.HOT, 95.0, 55));

        assertThat(sentDraft().kind()).isEqualTo(NotificationKind.MATCH);
    }

    @Test
    void warmMatchesWaitForTheBatch() {
        service.onMatchScored(UUID.randomUUID(), clock.instant(), scored(Band.WARM, 70.0, 20));

        then(batches).should().enqueue(USER, POSTING, 70.0, clock.instant());
        then(notifier).should(never()).notify(any(), any());
        assertThat(outcome()).isEqualTo(AlertOutcome.WARM_BATCH);
    }

    @Test
    void aRedeliveredEventIsIgnored() {
        UUID eventId = UUID.randomUUID();
        given(idempotency.firstDelivery(eventId)).willReturn(true, false);

        service.onMatchScored(eventId, clock.instant(), scored(Band.HOT, 70.0, 1));
        service.onMatchScored(eventId, clock.instant(), scored(Band.HOT, 70.0, 1));

        then(notifier).should().notify(any(), any());
    }

    @Test
    void theUsersThresholdDecidesWhatIsStrong() {
        NotificationPreference picky = NotificationPreference.defaults(USER, null, clock.instant());
        picky.apply(new PreferenceChanges(null, null, 95, null, null, null, null),
                clock.instant());
        given(preferences.getOrCreate(eq(USER), any())).willReturn(picky);

        service.onCvTailored(UUID.randomUUID(), tailored());
        service.onMatchScored(UUID.randomUUID(), clock.instant(), scored(Band.HOT, 90.0, 1));

        assertThat(sentDraft().kind()).isEqualTo(NotificationKind.MATCH);
    }

    @Test
    void aSavedJobThatClosesSoonIsNamedWithItsLastDay() {
        service.onSavedClosing(UUID.randomUUID(),
                new SavedJobClosing(USER, POSTING, java.time.Instant.parse("2026-12-17T22:30:00Z")));

        assertThat(sentDraft().kind()).isEqualTo(NotificationKind.SAVED_CLOSING);
        // 22:30 UTC on the 17th is already the 18th in Cairo.
        assertThat(sentDraft().body()).isEqualTo("You saved this job. The last day to apply is Fri 18 Dec.");
        assertThat(sentDraft().dedupeKey()).isEqualTo("SAVED_CLOSING:" + POSTING);
    }

    private NotificationDraft sentDraft() {
        ArgumentCaptor<NotificationDraft> draft = ArgumentCaptor.forClass(NotificationDraft.class);
        then(notifier).should().notify(eq(USER), draft.capture());
        return draft.getValue();
    }

    private AlertOutcome outcome() {
        return candidates.rows.get(new InMemoryAlertCandidates.Key(USER, POSTING)).outcome();
    }

    static MatchScored scored(Band band, Double fit, long ageMinutes) {
        return new MatchScored(USER, POSTING, true, fit, 0.8, band, 0.9, "fits", ageMinutes);
    }

    static CvTailored tailored() {
        return new CvTailored(USER, POSTING, UUID.randomUUID(), 77.0, "cv/x.pdf");
    }
}
