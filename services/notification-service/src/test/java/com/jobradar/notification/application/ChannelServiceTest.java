package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.application.port.WebPushKeys;
import com.jobradar.notification.application.view.ChannelView;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.starter.web.ApiException;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ChannelServiceTest {

    static final UUID USER = UUID.randomUUID();
    static final String P256DH = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[65]);
    static final String AUTH = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]);
    static final String FCM = "https://fcm.googleapis.com/fcm/send/abc123";

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    final DeliveryDispatcher dispatcher = mock(DeliveryDispatcher.class);
    final WebPushKeys keys = mock(WebPushKeys.class);
    final ChannelService service =
            new ChannelService(subscriptions, dispatcher, keys, NotificationSettings.defaults(), clock);

    @BeforeEach
    void setUp() {
        given(subscriptions.save(any())).willAnswer(i -> i.getArgument(0));
        given(subscriptions.findByUserIdAndKindAndTarget(any(), any(), any())).willReturn(Optional.empty());
        given(keys.publicKey()).willReturn(Optional.of("BPublicKey"));
    }

    @Test
    void addsAnNtfyTopic() {
        ChannelView view = service.add(USER, new NewChannel(ChannelKind.NTFY, "sara-jobs", true, null, null));

        assertThat(view.kind()).isEqualTo(ChannelKind.NTFY);
        assertThat(view.target()).isEqualTo("sara-jobs");
        assertThat(view.enabled()).isTrue();
    }

    @Test
    void aTelegramChatIdCannotBeTypedIn() {
        assertStatus(() -> service.add(USER, new NewChannel(ChannelKind.TELEGRAM, "12345", true, null, null)),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    void theSameChannelTwiceIsAConflict() {
        ChannelSubscription existing = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "sara-jobs", true, clock.instant());
        given(subscriptions.findByUserIdAndKindAndTarget(USER, ChannelKind.NTFY, "sara-jobs"))
                .willReturn(Optional.of(existing));

        assertStatus(() -> service.add(USER, new NewChannel(ChannelKind.NTFY, "sara-jobs", true, null, null)),
                HttpStatus.CONFLICT);
    }

    @Test
    void aWebPushSubscriptionIsShownByItsHostOnly() {
        ChannelView view = service.add(USER, new NewChannel(ChannelKind.WEB_PUSH, FCM, true, P256DH, AUTH));

        assertThat(view.target()).isEqualTo("fcm.googleapis.com");
    }

    @Test
    void aBrowserSubscribingAgainTurnsItsChannelBackOn() {
        ChannelSubscription existing =
                ChannelSubscription.webPush(UUID.randomUUID(), USER, FCM, P256DH, AUTH, false, clock.instant());
        given(subscriptions.findByUserIdAndKindAndTarget(USER, ChannelKind.WEB_PUSH, FCM)).willReturn(Optional.of(existing));

        ChannelView view = service.add(USER, new NewChannel(ChannelKind.WEB_PUSH, FCM, true, P256DH, AUTH));

        assertThat(view.id()).isEqualTo(existing.id());
        assertThat(existing.enabled()).isTrue();
    }

    @Test
    void pushEndpointsOutsideKnownPushServicesAreRefused() {
        assertStatus(() -> service.add(USER,
                new NewChannel(ChannelKind.WEB_PUSH, "https://attacker.example/hook", true, P256DH, AUTH)),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    void webPushNeedsServerKeys() {
        given(keys.publicKey()).willReturn(Optional.empty());

        assertStatus(() -> service.add(USER, new NewChannel(ChannelKind.WEB_PUSH, FCM, true, P256DH, AUTH)),
                HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void updatingWithTheListedTargetOnlyChangesTheSwitch() {
        ChannelSubscription existing =
                ChannelSubscription.webPush(UUID.randomUUID(), USER, FCM, P256DH, AUTH, true, clock.instant());
        given(subscriptions.findByIdAndUserId(existing.id(), USER)).willReturn(Optional.of(existing));

        ChannelView view = service.update(USER, existing.id(), "fcm.googleapis.com", false);

        assertThat(view.enabled()).isFalse();
        assertThat(existing.target()).isEqualTo(FCM);
    }

    @Test
    void anNtfyTopicCanBeRenamed() {
        ChannelSubscription existing = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "old-topic", true, clock.instant());
        given(subscriptions.findByIdAndUserId(existing.id(), USER)).willReturn(Optional.of(existing));

        assertThat(service.update(USER, existing.id(), "new-topic", null).target()).isEqualTo("new-topic");
    }

    @Test
    void anotherUsersChannelIsNotFound() {
        given(subscriptions.findByIdAndUserId(any(), any())).willReturn(Optional.empty());

        assertStatus(() -> service.delete(USER, UUID.randomUUID()), HttpStatus.NOT_FOUND);
    }

    @Test
    void aFailedTestIsABadGateway() throws ChannelException {
        ChannelSubscription existing = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "sara-jobs", true, clock.instant());
        given(subscriptions.findByIdAndUserId(existing.id(), USER)).willReturn(Optional.of(existing));
        willThrow(ChannelException.transientFailure("ntfy answered 500")).given(dispatcher).sendTest(existing);

        assertStatus(() -> service.test(USER, existing.id()), HttpStatus.BAD_GATEWAY);
    }

    @Test
    void listsInCreationOrder() {
        ChannelSubscription a = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "a", true, clock.instant());
        ChannelSubscription b = ChannelSubscription.email(UUID.randomUUID(), USER, "s@example.com", false, clock.instant());
        given(subscriptions.findByUserIdOrderByCreatedAtAsc(USER)).willReturn(List.of(a, b));

        assertThat(service.list(USER)).extracting(ChannelView::id).containsExactly(a.id(), b.id());
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.status()).isEqualTo(status));
    }
}
