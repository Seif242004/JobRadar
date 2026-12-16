package com.jobradar.notification.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.notification.application.port.DeliveryStore;
import com.jobradar.notification.application.port.DeliveryStore.NewDelivery;
import com.jobradar.notification.application.port.NotificationRepository;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.application.view.NotificationView;
import com.jobradar.notification.domain.DeliveryPlanner;
import com.jobradar.notification.domain.DeliveryPlanner.Plan;
import com.jobradar.notification.domain.Notification;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationPreference;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single entry point for telling a user something: writes the in-app row, plans the channel
 * deliveries (enabled channels, daily cap, quiet hours) and announces the notification after commit.
 * A draft whose dedupe key was already used for this user is dropped, so a redelivered or re-scored
 * event can never notify twice.
 */
@Service
public class Notifier {

    private static final Logger log = LoggerFactory.getLogger(Notifier.class);

    private final NotificationRepository notifications;
    private final SubscriptionRepository subscriptions;
    private final DeliveryStore deliveries;
    private final PreferencesService preferences;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public Notifier(NotificationRepository notifications, SubscriptionRepository subscriptions,
            DeliveryStore deliveries, PreferencesService preferences, ApplicationEventPublisher events, Clock clock) {
        this.notifications = notifications;
        this.subscriptions = subscriptions;
        this.deliveries = deliveries;
        this.preferences = preferences;
        this.events = events;
        this.clock = clock;
    }

    /** @return the new notification's id, or empty when it was a duplicate */
    @Transactional
    public Optional<UUID> notify(UUID userId, NotificationDraft draft) {
        if (draft.dedupeKey() != null && notifications.existsByUserIdAndDedupeKey(userId, draft.dedupeKey())) {
            log.debug("Skipping duplicate notification {} for user {}", draft.dedupeKey(), userId);
            return Optional.empty();
        }
        Instant now = clock.instant();
        NotificationPreference preference = preferences.getOrCreate(userId, null);
        long pushesToday = draft.kind().countsTowardCap()
                ? notifications.countPushedSince(userId, DeliveryPlanner.startOfDay(now, preference.zone()))
                : 0;
        Plan plan = DeliveryPlanner.plan(draft.kind(), preference, subscriptions.findByUserIdAndEnabledTrue(userId),
                pushesToday, now);

        UUID id = UuidV7.next(clock);
        Notification notification = notifications.saveAndFlush(
                Notification.create(id, userId, draft, plan.pushed() && draft.kind().countsTowardCap(), now));
        deliveries.insertAll(plan.deliveries().stream()
                .map(d -> new NewDelivery(UuidV7.next(clock), id, userId, d.subscriptionId(), d.channel(), d.notBefore()))
                .toList());
        log.info("Notification {} kind={} user={} deliveries={} hold={}", id, draft.kind(), userId,
                plan.deliveries().size(), plan.hold());
        events.publishEvent(new NotificationCreated(userId, NotificationView.of(notification), plan.pushed()));
        return Optional.of(id);
    }
}
