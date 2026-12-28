package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.InterviewSoon;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.ApplicationViewStore;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.notification.domain.NotificationPreference;
import com.jobradar.notification.domain.PostingInfo;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ApplicationActivityServiceTest {

    static final UUID USER = UUID.randomUUID();
    static final UUID APP = UUID.randomUUID();
    static final UUID POSTING = UUID.randomUUID();

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final ApplicationViewStore applications = mock(ApplicationViewStore.class);
    final PostingLookup postings = mock(PostingLookup.class);
    final Notifier notifier = mock(Notifier.class);
    final PreferencesService preferences = mock(PreferencesService.class);
    final IdempotentConsumer idempotency = mock(IdempotentConsumer.class);
    final ApplicationActivityService service =
            new ApplicationActivityService(applications, postings, notifier, preferences, idempotency, clock);

    @BeforeEach
    void setUp() {
        given(idempotency.firstDelivery(any())).willReturn(true);
        given(postings.find(POSTING)).willReturn(Optional.of(new PostingInfo(POSTING, "Data Intern", "Nile", null)));
    }

    @Test
    void aProposalWaitsInTheReviewQueue() {
        service.onProposed(UUID.randomUUID(), new ApplicationProposed(USER, APP, POSTING, ApplyChannel.EMAIL));

        then(applications).should().upsertStatus(APP, USER, POSTING, ApplicationStatus.PROPOSED, clock.instant());
        assertThat(draft().kind()).isEqualTo(NotificationKind.PROPOSED);
        assertThat(draft().body()).isEqualTo("Data Intern at Nile. Review it in the queue.");
    }

    @Test
    void theUsersOwnApprovalIsNotAnnounced() {
        service.onApproved(UUID.randomUUID(), new ApplicationApproved(USER, APP, POSTING));

        then(applications).should().upsertStatus(APP, USER, POSTING, ApplicationStatus.APPROVED, clock.instant());
        then(notifier).should(never()).notify(any(), any());
    }

    @Test
    void anInterviewIsAnnouncedInTheUsersOwnTimeAndOpensThePractice() {
        given(preferences.getOrCreate(USER, null)).willReturn(NotificationPreference.defaults(USER, null, clock.instant()));
        service.onInterviewSoon(UUID.randomUUID(),
                new InterviewSoon(USER, APP, POSTING, Instant.parse("2026-12-17T09:00:00Z")));

        assertThat(draft().kind()).isEqualTo(NotificationKind.INTERVIEW);
        assertThat(draft().title()).isEqualTo("Interview Thu 17 Dec at 11:00: Data Intern at Nile");
        assertThat(draft().link()).isEqualTo("/postings/" + POSTING + "?practise=1");
    }

    @Test
    void anInterviewThatIsOverIsNotAnnounced() {
        service.onInterviewSoon(UUID.randomUUID(),
                new InterviewSoon(USER, APP, POSTING, Instant.parse("2026-12-16T09:00:00Z")));

        then(notifier).should(never()).notify(any(), any());
    }

    @Test
    void aSentApplicationStartsTheFollowUpClock() {
        Instant sentAt = Instant.parse("2026-12-16T09:58:00Z");
        service.onSent(UUID.randomUUID(), new ApplicationSent(USER, APP, POSTING, sentAt));

        then(applications).should().markSent(APP, USER, POSTING, sentAt, clock.instant());
        assertThat(draft().kind()).isEqualTo(NotificationKind.SENT);
    }

    @Test
    void anEmployersAnswerIsAnInAppReply() {
        service.onStatusChanged(UUID.randomUUID(), clock.instant(),
                new ApplicationStatusChanged(USER, APP, POSTING, ApplicationStatus.SENT, ApplicationStatus.OFFER));

        then(applications).should().upsertStatus(APP, USER, POSTING, ApplicationStatus.OFFER, clock.instant());
        assertThat(draft().kind()).isEqualTo(NotificationKind.REPLY);
        assertThat(draft().title()).isEqualTo("Offer received: Data Intern at Nile");
    }

    @Test
    void aManualApplyCountsAsSent() {
        Instant occurred = Instant.parse("2026-12-16T08:00:00Z");
        service.onStatusChanged(UUID.randomUUID(), occurred, new ApplicationStatusChanged(USER, APP, POSTING,
                ApplicationStatus.APPROVED, ApplicationStatus.APPLIED_MANUALLY));

        then(applications).should().markSent(APP, USER, POSTING, occurred, clock.instant());
        then(notifier).should(never()).notify(any(), any());
    }

    @Test
    void duplicatesAreIgnored() {
        UUID eventId = UUID.randomUUID();
        given(idempotency.firstDelivery(eventId)).willReturn(false);

        service.onProposed(eventId, new ApplicationProposed(USER, APP, POSTING, ApplyChannel.EMAIL));

        then(applications).shouldHaveNoInteractions();
        then(notifier).shouldHaveNoInteractions();
    }

    private NotificationDraft draft() {
        ArgumentCaptor<NotificationDraft> draft = ArgumentCaptor.forClass(NotificationDraft.class);
        then(notifier).should().notify(eq(USER), draft.capture());
        return draft.getValue();
    }
}
