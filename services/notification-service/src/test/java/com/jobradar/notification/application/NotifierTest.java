package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.DeliveryStore;
import com.jobradar.notification.application.port.DeliveryStore.NewDelivery;
import com.jobradar.notification.application.port.NotificationRepository;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.notification.domain.Notification;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.notification.domain.NotificationPreference;
import com.jobradar.notification.domain.PreferenceChanges;
import com.jobradar.notification.domain.QuietHours;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class NotifierTest {

    static final UUID USER = UUID.randomUUID();

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final NotificationRepository notifications = mock(NotificationRepository.class);
    final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    final DeliveryStore deliveries = mock(DeliveryStore.class);
    final PreferencesService preferences = mock(PreferencesService.class);
    final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    final NotificationPreference preference = NotificationPreference.defaults(USER, null, clock.instant());
    final ChannelSubscription ntfy = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "topic-1", true, clock.instant());
    final ChannelSubscription email =
            ChannelSubscription.email(UUID.randomUUID(), USER, "me@example.com", true, clock.instant());
    Notifier notifier;

    @BeforeEach
    void setUp() {
        given(preferences.getOrCreate(eq(USER), any())).willReturn(preference);
        given(subscriptions.findByUserIdAndEnabledTrue(USER)).willReturn(List.of(ntfy, email));
        given(notifications.saveAndFlush(any())).willAnswer(i -> i.getArgument(0));
        notifier = new Notifier(notifications, subscriptions, deliveries, preferences, events, clock);
    }

    @Test
    void storesTheInAppRowAndOneDeliveryPerUsableChannel() {
        Optional<UUID> id = notifier.notify(USER, draft(NotificationKind.APPLY_NOW, "APPLY_NOW:1"));

        assertThat(id).isPresent();
        Notification saved = savedNotification();
        assertThat(saved.pushed()).isTrue();
        List<NewDelivery> planned = plannedDeliveries();
        assertThat(planned).extracting(NewDelivery::channel)
                .containsExactlyInAnyOrder(ChannelKind.NTFY, ChannelKind.EMAIL);
        assertThat(planned).allSatisfy(d -> {
            assertThat(d.notificationId()).isEqualTo(id.get());
            assertThat(d.notBefore()).isEqualTo(clock.instant());
        });
        ArgumentCaptor<NotificationCreated> created = ArgumentCaptor.forClass(NotificationCreated.class);
        then(events).should().publishEvent(created.capture());
        assertThat(created.getValue().hasDeliveries()).isTrue();
        assertThat(created.getValue().notification().kind()).isEqualTo("APPLY_NOW");
    }

    @Test
    void aRepeatedDedupeKeyIsDropped() {
        given(notifications.existsByUserIdAndDedupeKey(USER, "MATCH:1")).willReturn(true);

        assertThat(notifier.notify(USER, draft(NotificationKind.MATCH, "MATCH:1"))).isEmpty();

        then(notifications).should(never()).saveAndFlush(any());
        then(events).should(never()).publishEvent(any(Object.class));
    }

    @Test
    void inAppOnlyKindsHaveNoDeliveries() {
        notifier.notify(USER, draft(NotificationKind.REPLY, "STATUS:1"));

        assertThat(savedNotification().pushed()).isFalse();
        assertThat(plannedDeliveries()).isEmpty();
    }

    @Test
    void theCapCountsTodaysPushesFromLocalMidnight() {
        preference.apply(new PreferenceChanges(null, null, null, 2, null, null, null), clock.instant());
        // Cairo midnight on the 16th is 22:00 UTC on the 15th.
        given(notifications.countPushedSince(USER, Instant.parse("2026-12-15T22:00:00Z"))).willReturn(2L);

        notifier.notify(USER, draft(NotificationKind.MATCH, "MATCH:2"));

        assertThat(savedNotification().pushed()).isFalse();
        assertThat(plannedDeliveries()).isEmpty();
    }

    @Test
    void quietHoursHoldTheDeliveriesWithoutDroppingThem() {
        preference.apply(new PreferenceChanges(Optional.of(new QuietHours(LocalTime.of(11, 0), LocalTime.of(13, 0))),
                null, null, null, null, null, null), clock.instant());
        clock.set(Instant.parse("2026-12-16T09:30:00Z")); // 11:30 in Cairo

        notifier.notify(USER, draft(NotificationKind.MATCH, "MATCH:3"));

        assertThat(plannedDeliveries()).singleElement()
                .satisfies(d -> assertThat(d.notBefore()).isEqualTo(Instant.parse("2026-12-16T11:00:00Z")));
        assertThat(savedNotification().pushed()).isTrue();
    }

    private Notification savedNotification() {
        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        then(notifications).should().saveAndFlush(saved.capture());
        return saved.getValue();
    }

    @SuppressWarnings("unchecked")
    private List<NewDelivery> plannedDeliveries() {
        ArgumentCaptor<List<NewDelivery>> planned = ArgumentCaptor.forClass(List.class);
        then(deliveries).should().insertAll(planned.capture());
        return planned.getValue();
    }

    static NotificationDraft draft(NotificationKind kind, String dedupeKey) {
        return new NotificationDraft(kind, "Title", "Body", "/postings/1", null, dedupeKey);
    }
}
