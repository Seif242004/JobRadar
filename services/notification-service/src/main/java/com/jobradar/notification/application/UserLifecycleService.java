package com.jobradar.notification.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.notification.application.port.LiveFeed;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.application.port.UserDataEraser;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Default preferences for new accounts, and erasure for deleted ones. */
@Service
public class UserLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(UserLifecycleService.class);

    private final PreferencesService preferences;
    private final SubscriptionRepository subscriptions;
    private final UserDataEraser eraser;
    private final LiveFeed liveFeed;
    private final IdempotentConsumer idempotency;
    private final Clock clock;

    public UserLifecycleService(PreferencesService preferences, SubscriptionRepository subscriptions,
            UserDataEraser eraser, LiveFeed liveFeed, IdempotentConsumer idempotency, Clock clock) {
        this.preferences = preferences;
        this.subscriptions = subscriptions;
        this.eraser = eraser;
        this.liveFeed = liveFeed;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    /**
     * Creates the default preferences with the account email, and an EMAIL channel for that address
     * that starts switched off: email is opt-in, but the user only has to flip a switch.
     */
    @Transactional
    public void onRegistered(java.util.UUID eventId, UserRegistered event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        preferences.getOrCreate(event.userId(), event.email());
        if (event.email() != null && !event.email().isBlank()
                && !subscriptions.existsByUserIdAndKind(event.userId(), ChannelKind.EMAIL)) {
            try {
                subscriptions.save(ChannelSubscription.email(UuidV7.next(clock), event.userId(), event.email(), false,
                        clock.instant()));
            } catch (IllegalArgumentException e) {
                log.warn("Account email of user {} is not usable for the EMAIL channel", event.userId());
            }
        }
        log.info("Notification preferences ready for user {}", event.userId());
    }

    @Transactional
    public void onDeleted(java.util.UUID eventId, UserDeleted event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        int rows = eraser.erase(event.userId());
        liveFeed.disconnect(event.userId());
        log.info("Erased notification data of user {} ({} rows)", event.userId(), rows);
    }
}
