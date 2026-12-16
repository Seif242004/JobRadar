package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.ChannelSender;
import com.jobradar.notification.application.port.DeliveryStore;
import com.jobradar.notification.application.port.DeliveryStore.DeliveryJob;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.notification.domain.DeliveryStatus;
import com.jobradar.notification.domain.NotificationKind;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DeliveryDispatcherTest {

    static final UUID USER = UUID.randomUUID();

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final DeliveryStore store = mock(DeliveryStore.class);
    final RecordingSender ntfy = new RecordingSender(ChannelKind.NTFY);
    final RecordingSender telegram = new RecordingSender(ChannelKind.TELEGRAM);
    DeliveryDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new DeliveryDispatcher(store, List.of(ntfy, telegram), NotificationSettings.defaults(), clock);
    }

    @Test
    void aSuccessfulSendIsMarkedSentWithAnAbsoluteLink() {
        UUID id = claimable(job(ChannelKind.NTFY, 1));

        assertThat(dispatcher.dispatch(id)).isEqualTo(DeliveryStatus.SENT);

        then(store).should().markSent(id, clock.instant());
        assertThat(ntfy.sent).singleElement().satisfies(m -> {
            assertThat(m.url()).isEqualTo(URI.create("http://localhost:5173/postings/1"));
            assertThat(m.urgent()).isTrue();
        });
        then(store).should().claim(id, clock.instant(), clock.instant().plus(Duration.ofMinutes(2)));
    }

    @Test
    void aTransientFailureIsRetriedWithBackOff() {
        ntfy.failure = ChannelException.transientFailure("ntfy answered HTTP 503");
        UUID id = claimable(job(ChannelKind.NTFY, 2));

        assertThat(dispatcher.dispatch(id)).isEqualTo(DeliveryStatus.PENDING);

        then(store).should().markRetry(id, "ntfy answered HTTP 503", clock.instant().plus(Duration.ofMinutes(2)));
    }

    @Test
    void theLastAttemptFailsForGood() {
        ntfy.failure = ChannelException.transientFailure("timeout");
        UUID id = claimable(job(ChannelKind.NTFY, 5));

        assertThat(dispatcher.dispatch(id)).isEqualTo(DeliveryStatus.FAILED);

        then(store).should().markFailed(id, "timeout", clock.instant());
    }

    @Test
    void aGoneSubscriptionIsSwitchedOff() {
        telegram.failure = ChannelException.subscriptionGone("bot blocked");
        DeliveryJob job = job(ChannelKind.TELEGRAM, 1);
        UUID id = claimable(job);

        assertThat(dispatcher.dispatch(id)).isEqualTo(DeliveryStatus.FAILED);

        then(store).should().disableSubscription(job.subscriptionId(), "bot blocked", clock.instant());
        then(store).should(never()).markRetry(any(), anyString(), any());
    }

    @Test
    void oneFailingChannelNeverBlocksAnother() {
        telegram.failure = ChannelException.transientFailure("Telegram is unreachable");
        UUID failing = claimable(job(ChannelKind.TELEGRAM, 1));
        UUID working = claimable(job(ChannelKind.NTFY, 1));
        given(store.findDue(eq(clock.instant()), any(Integer.class))).willReturn(List.of(failing, working));

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        then(store).should().markRetry(eq(failing), anyString(), any());
        then(store).should().markSent(working, clock.instant());
    }

    @Test
    void anUnexpectedBugIsTreatedAsTransient() {
        ntfy.bug = new IllegalStateException("boom");
        UUID id = claimable(job(ChannelKind.NTFY, 1));

        assertThat(dispatcher.dispatch(id)).isEqualTo(DeliveryStatus.PENDING);
        then(store).should().markRetry(eq(id), eq("IllegalStateException: boom"), any());
    }

    @Test
    void aSwitchedOffOrUnconfiguredChannelIsSkipped() {
        DeliveryJob off = new DeliveryJob(UUID.randomUUID(), UUID.randomUUID(), USER, ChannelKind.NTFY, 1,
                UUID.randomUUID(), "topic", null, null, true, false, NotificationKind.MATCH, "t", "b", "/");
        UUID offId = claimable(off);
        assertThat(dispatcher.dispatch(offId)).isEqualTo(DeliveryStatus.SKIPPED);

        UUID emailId = claimable(job(ChannelKind.EMAIL, 1));
        assertThat(dispatcher.dispatch(emailId)).isEqualTo(DeliveryStatus.SKIPPED);
        then(store).should().markSkipped(emailId, "EMAIL is not configured on this server", clock.instant());
        assertThat(ntfy.sent).isEmpty();
    }

    @Test
    void aRowClaimedElsewhereIsLeftAlone() {
        UUID id = UUID.randomUUID();
        given(store.claim(eq(id), any(), any())).willReturn(Optional.empty());

        assertThat(dispatcher.dispatch(id)).isEqualTo(DeliveryStatus.PENDING);
        assertThat(ntfy.sent).isEmpty();
    }

    @Test
    void aTestMessageReportsTheChannelsError() {
        ntfy.failure = ChannelException.permanent("ntfy answered HTTP 400");
        ChannelSubscription subscription = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "t", true, clock.instant());

        assertThatThrownBy(() -> dispatcher.sendTest(subscription)).hasMessage("ntfy answered HTTP 400");
    }

    private UUID claimable(DeliveryJob job) {
        given(store.claim(eq(job.deliveryId()), any(), any())).willReturn(Optional.of(job));
        return job.deliveryId();
    }

    static DeliveryJob job(ChannelKind channel, int attempt) {
        return new DeliveryJob(UUID.randomUUID(), UUID.randomUUID(), USER, channel, attempt, UUID.randomUUID(),
                "target", null, null, true, true, NotificationKind.APPLY_NOW, "Apply now: X", "Fit 90", "/postings/1");
    }

    static final class RecordingSender implements ChannelSender {

        final ChannelKind kind;
        final List<OutboundMessage> sent = new ArrayList<>();
        ChannelException failure;
        RuntimeException bug;

        RecordingSender(ChannelKind kind) {
            this.kind = kind;
        }

        @Override
        public ChannelKind kind() {
            return kind;
        }

        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public void send(OutboundMessage message, Destination destination) throws ChannelException {
            if (failure != null) {
                throw failure;
            }
            if (bug != null) {
                throw bug;
            }
            sent.add(message);
        }
    }
}
