package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.PendingBatchStore;
import com.jobradar.notification.application.port.PendingBatchStore.PendingItem;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.notification.domain.PostingInfo;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionOperations;

class WarmBatchServiceTest {

    final TestClock clock = TestClock.at("2026-12-16T09:00:04Z");
    final PendingBatchStore batches = mock(PendingBatchStore.class);
    final PostingLookup postings = mock(PostingLookup.class);
    final Notifier notifier = mock(Notifier.class);
    final WarmBatchService service =
            new WarmBatchService(batches, postings, notifier, TransactionOperations.withoutTransaction(), clock);

    @Test
    void oneMessagePerUserListingTheirQueuedMatches() {
        UUID user = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        given(batches.usersWithPending()).willReturn(List.of(user));
        given(batches.claim(user, clock.instant())).willReturn(List.of(new PendingItem(a, 78.0), new PendingItem(b, 71.0)));
        given(postings.findAll(List.of(a, b))).willReturn(Map.of(a, new PostingInfo(a, "Backend Intern", "Acme", null)));
        given(notifier.notify(any(), any())).willReturn(Optional.of(UUID.randomUUID()));

        assertThat(service.run()).isEqualTo(1);

        ArgumentCaptor<NotificationDraft> draft = ArgumentCaptor.forClass(NotificationDraft.class);
        then(notifier).should().notify(eq(user), draft.capture());
        assertThat(draft.getValue().kind()).isEqualTo(NotificationKind.WARM_BATCH);
        assertThat(draft.getValue().body()).isEqualTo("• Backend Intern at Acme (fit 78)\n• a new posting (fit 71)");
        // The run's hour is the dedupe key: a retried run in the same hour cannot notify twice.
        assertThat(draft.getValue().dedupeKey()).isEqualTo("WARM_BATCH:2026-12-16T09:00:00Z");
    }

    @Test
    void nothingLeftAfterClaimingMeansNoMessage() {
        UUID user = UUID.randomUUID();
        given(batches.usersWithPending()).willReturn(List.of(user));
        given(batches.claim(user, clock.instant())).willReturn(List.of());

        assertThat(service.run()).isZero();
        then(notifier).should(never()).notify(any(), any());
    }
}
