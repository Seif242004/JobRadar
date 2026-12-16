package com.jobradar.notification.application;

import com.jobradar.notification.application.port.ChannelSender;
import com.jobradar.notification.application.port.ChannelSender.Destination;
import com.jobradar.notification.application.port.DeliveryStore;
import com.jobradar.notification.application.port.DeliveryStore.DeliveryJob;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.notification.domain.DeliveryStatus;
import com.jobradar.notification.domain.NotificationDraft;
import com.jobradar.notification.domain.NotificationTexts;
import com.jobradar.notification.domain.RetryPolicy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sends claimed deliveries, one channel at a time and each in isolation: a failing push service
 * records its error on its own row and schedules a retry; the other channels of the same
 * notification are unaffected. No database transaction is held open during a network call.
 */
@Service
public class DeliveryDispatcher {

    private static final Logger log = LoggerFactory.getLogger(DeliveryDispatcher.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final DeliveryStore store;
    private final Map<ChannelKind, ChannelSender> senders = new EnumMap<>(ChannelKind.class);
    private final NotificationSettings settings;
    private final RetryPolicy retry;
    private final Clock clock;

    public DeliveryDispatcher(DeliveryStore store, List<ChannelSender> senders, NotificationSettings settings,
            Clock clock) {
        this.store = store;
        senders.forEach(s -> this.senders.put(s.kind(), s));
        this.settings = settings;
        NotificationSettings.Delivery d = settings.delivery();
        this.retry = new RetryPolicy(d.maxAttempts(), d.firstRetry(), d.retryFactor(), d.maxRetry());
        this.clock = clock;
    }

    /** The retry poller: every due delivery, including claims whose dispatcher died. */
    public int dispatchDue() {
        List<UUID> due = store.findDue(clock.instant(), settings.delivery().batchSize());
        int sent = 0;
        for (UUID id : due) {
            if (dispatch(id) == DeliveryStatus.SENT) {
                sent++;
            }
        }
        return sent;
    }

    /** Right after a notification commits: its deliveries that are due now (not those held by quiet hours). */
    public void dispatchNotification(UUID notificationId) {
        store.findDueForNotification(notificationId, clock.instant()).forEach(this::dispatch);
    }

    /** @return the status after this attempt: PENDING when a retry is scheduled or another dispatcher holds the row */
    public DeliveryStatus dispatch(UUID deliveryId) {
        Instant now = clock.instant();
        Optional<DeliveryJob> claimed = store.claim(deliveryId, now, now.plus(settings.delivery().lease()));
        if (claimed.isEmpty()) {
            return DeliveryStatus.PENDING;
        }
        DeliveryJob job = claimed.get();
        ChannelSender sender = senders.get(job.channel());
        if (!job.subscriptionActive() || !job.channelEnabled()) {
            store.markSkipped(deliveryId, "channel disabled or removed before sending", now);
            return DeliveryStatus.SKIPPED;
        }
        if (sender == null || !sender.configured()) {
            store.markSkipped(deliveryId, job.channel() + " is not configured on this server", now);
            return DeliveryStatus.SKIPPED;
        }
        OutboundMessage message = new OutboundMessage(job.notificationId(), job.kind(), job.title(), job.body(),
                settings.absolute(job.link()));
        try {
            sender.send(message, new Destination(job.target(), job.p256dh(), job.authSecret()));
            store.markSent(deliveryId, clock.instant());
            return DeliveryStatus.SENT;
        } catch (ChannelException e) {
            return recordFailure(job, e.getMessage(), e.permanent(), e.subscriptionGone());
        } catch (RuntimeException e) {
            // A bug or an unexpected client error must not kill the poller; treat it as transient.
            log.warn("Unexpected error sending delivery {} on {}", deliveryId, job.channel(), e);
            return recordFailure(job, e.getClass().getSimpleName() + ": " + e.getMessage(), false, false);
        }
    }

    /** A channel test from the settings page: sent synchronously so the user sees the result. */
    public void sendTest(ChannelSubscription subscription) throws ChannelException {
        ChannelSender sender = senders.get(subscription.kind());
        if (sender == null || !sender.configured()) {
            throw ChannelException.permanent(subscription.kind() + " is not configured on this server");
        }
        NotificationDraft draft = NotificationTexts.test(subscription.kind());
        sender.send(new OutboundMessage(null, draft.kind(), draft.title(), draft.body(), settings.absolute(draft.link())),
                new Destination(subscription.target(), subscription.p256dh(), subscription.authSecret()));
    }

    public boolean configured(ChannelKind kind) {
        ChannelSender sender = senders.get(kind);
        return sender != null && sender.configured();
    }

    private DeliveryStatus recordFailure(DeliveryJob job, String error, boolean permanent, boolean subscriptionGone) {
        Instant now = clock.instant();
        String message = truncate(error);
        if (subscriptionGone && job.subscriptionId() != null) {
            store.disableSubscription(job.subscriptionId(), message, now);
        }
        Optional<Duration> delay = permanent ? Optional.empty() : retry.delayAfter(job.attempt());
        if (delay.isEmpty()) {
            log.warn("Delivery {} on {} failed for good after {} attempt(s): {}", job.deliveryId(), job.channel(),
                    job.attempt(), message);
            store.markFailed(job.deliveryId(), message, now);
            return DeliveryStatus.FAILED;
        }
        log.info("Delivery {} on {} failed (attempt {}), retrying in {}: {}", job.deliveryId(), job.channel(),
                job.attempt(), delay.get(), message);
        store.markRetry(job.deliveryId(), message, now.plus(delay.get()));
        return DeliveryStatus.PENDING;
    }

    private static String truncate(String error) {
        String value = error == null ? "unknown error" : error;
        return value.length() > MAX_ERROR_LENGTH ? value.substring(0, MAX_ERROR_LENGTH) : value;
    }
}
