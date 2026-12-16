package com.jobradar.notification.application.port;

import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.NotificationKind;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Delivery rows: one per notification and channel subscription. Claims are atomic, so the immediate
 * after-commit dispatch, the retry poller and a second instance never send the same row twice.
 */
public interface DeliveryStore {

    record NewDelivery(UUID id, UUID notificationId, UUID userId, UUID subscriptionId, ChannelKind channel,
            Instant notBefore) {}

    /**
     * A claimed delivery with everything needed to send it.
     *
     * @param attempt             the number of this attempt (1 for the first)
     * @param subscriptionActive  false when the subscription was removed or disabled since planning
     * @param channelEnabled      the user's per-channel switch, read at send time
     */
    record DeliveryJob(UUID deliveryId, UUID notificationId, UUID userId, ChannelKind channel, int attempt,
            UUID subscriptionId, String target, String p256dh, String authSecret, boolean subscriptionActive,
            boolean channelEnabled, NotificationKind kind, String title, String body, String link) {}

    void insertAll(List<NewDelivery> deliveries);

    /** Deliveries whose time has come, including claims whose lease ran out. */
    List<UUID> findDue(Instant now, int limit);

    List<UUID> findDueForNotification(UUID notificationId, Instant now);

    Optional<DeliveryJob> claim(UUID deliveryId, Instant now, Instant leaseUntil);

    void markSent(UUID deliveryId, Instant now);

    void markRetry(UUID deliveryId, String error, Instant nextAttemptAt);

    void markFailed(UUID deliveryId, String error, Instant now);

    void markSkipped(UUID deliveryId, String reason, Instant now);

    /** Switches a subscription off after a permanent failure (an expired push subscription, a blocked bot). */
    void disableSubscription(UUID subscriptionId, String reason, Instant now);
}
