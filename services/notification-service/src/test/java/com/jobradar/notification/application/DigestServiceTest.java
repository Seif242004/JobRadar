package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.Band;
import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.AlertCandidateStore;
import com.jobradar.notification.application.port.ApplicationViewStore;
import com.jobradar.notification.application.port.ApplicationViewStore.TrackedApplication;
import com.jobradar.notification.application.port.DigestRunStore;
import com.jobradar.notification.application.port.DigestRunStore.DigestRun;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.application.port.PreferenceRepository;
import com.jobradar.notification.domain.DigestSummary;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.notification.domain.NotificationPreference;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionOperations;

class DigestServiceTest {

    static final UUID USER = UUID.randomUUID();
    static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    /** 08:05 in Cairo. */
    final TestClock clock = TestClock.at("2026-12-16T06:05:00Z");
    final PreferenceRepository preferences = mock(PreferenceRepository.class);
    final DigestRunStore runs = mock(DigestRunStore.class);
    final AlertCandidateStore candidates = mock(AlertCandidateStore.class);
    final ApplicationViewStore applications = mock(ApplicationViewStore.class);
    final PostingLookup postings = mock(PostingLookup.class);
    final Notifier notifier = mock(Notifier.class);
    final Instant yesterdaysRun = Instant.parse("2026-12-15T06:00:00Z");
    DigestService service;

    @BeforeEach
    void setUp() {
        given(preferences.findByDigestEnabledTrue())
                .willReturn(List.of(NotificationPreference.defaults(USER, null, clock.instant())));
        given(runs.lastRun(USER)).willReturn(Optional.of(new DigestRun(TODAY.minusDays(1), yesterdaysRun)));
        given(runs.tryStart(USER, TODAY, clock.instant())).willReturn(true);
        given(postings.find(any())).willReturn(Optional.empty());
        given(notifier.notify(any(), any())).willReturn(Optional.of(UUID.randomUUID()));
        service = new DigestService(preferences, runs, candidates, applications, postings, notifier,
                TransactionOperations.withoutTransaction(), clock);
    }

    @Test
    void theMorningDigestCountsWhatHappenedSinceTheLastOne() {
        given(candidates.countNew(USER, Band.HOT, yesterdaysRun)).willReturn(2);
        given(candidates.countNew(USER, Band.WARM, yesterdaysRun)).willReturn(5);
        given(applications.countByStatus(USER, ApplicationStatus.PROPOSED)).willReturn(1);
        TrackedApplication stale = new TrackedApplication(UUID.randomUUID(), USER, UUID.randomUUID(),
                ApplicationStatus.SENT, clock.instant().minus(Duration.ofDays(9)));
        given(applications.findFollowUpsDue(USER, clock.instant().minus(Duration.ofDays(7)))).willReturn(List.of(stale));

        assertThat(service.runDue()).isEqualTo(1);

        ArgumentCaptor<NotificationDraft> drafts = ArgumentCaptor.forClass(NotificationDraft.class);
        then(notifier).should(org.mockito.Mockito.times(2)).notify(eq(USER), drafts.capture());
        assertThat(drafts.getAllValues()).extracting(NotificationDraft::kind)
                .containsExactly(NotificationKind.FOLLOW_UP, NotificationKind.DIGEST);
        assertThat(drafts.getAllValues().get(0).body()).startsWith("Sent 9 days ago");
        assertThat(drafts.getAllValues().get(1).body())
                .contains("2 new top matches and 5 other new matches", "1 application waiting", "1 follow-up due");
        then(applications).should().markFollowUpNotified(stale.applicationId(), clock.instant());
        then(runs).should().finish(eq(USER), eq(TODAY), eq(new DigestSummary(2, 5, 1, 1)), any());
    }

    @Test
    void notBeforeTheUsersDigestTime() {
        clock.set(Instant.parse("2026-12-16T05:55:00Z")); // 07:55 in Cairo

        assertThat(service.runDue()).isZero();
        then(runs).should(never()).tryStart(any(), any(), any());
    }

    @Test
    void anotherInstanceAlreadyRanToday() {
        given(runs.tryStart(USER, TODAY, clock.instant())).willReturn(false);

        assertThat(service.runDue()).isZero();
        then(notifier).should(never()).notify(any(), any());
    }

    @Test
    void aQuietDaySendsNothingButIsRecorded() {
        assertThat(service.runDue()).isEqualTo(1);

        then(notifier).should(never()).notify(any(), any());
        then(runs).should().finish(USER, TODAY, new DigestSummary(0, 0, 0, 0), null);
    }

    @Test
    void oneUsersFailureDoesNotStopTheOthers() {
        UUID other = UUID.randomUUID();
        given(preferences.findByDigestEnabledTrue()).willReturn(List.of(
                NotificationPreference.defaults(other, null, clock.instant()),
                NotificationPreference.defaults(USER, null, clock.instant())));
        given(runs.lastRun(other)).willThrow(new IllegalStateException("db hiccup"));

        assertThat(service.runDue()).isEqualTo(1);
    }
}
