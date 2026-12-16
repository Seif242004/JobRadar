package com.jobradar.notification.application;

import com.jobradar.notification.application.port.LiveFeed;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * After a notification commits: pushes it to the user's open tabs and starts the channel sends on Boot's
 * task executor (virtual threads: a send mostly waits on a push service), so a slow push service never
 * holds up the Kafka consumer that caused it. Sends that fail here, or never start because the instance
 * dies, are picked up by the retry poller.
 */
@Component
public class NotificationFanout {

    private static final Logger log = LoggerFactory.getLogger(NotificationFanout.class);

    private final LiveFeed liveFeed;
    private final DeliveryDispatcher dispatcher;
    private final Executor executor;

    public NotificationFanout(LiveFeed liveFeed, DeliveryDispatcher dispatcher,
            @Qualifier("applicationTaskExecutor") Executor executor) {
        this.liveFeed = liveFeed;
        this.dispatcher = dispatcher;
        this.executor = executor;
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onCreated(NotificationCreated event) {
        try {
            liveFeed.publish(event.userId(), event.notification());
        } catch (RuntimeException e) {
            // The live stream is best effort; the row is stored and the next page load shows it.
            log.debug("Live stream publish failed for user {}: {}", event.userId(), e.getMessage());
        }
        if (event.hasDeliveries()) {
            executor.execute(() -> dispatcher.dispatchNotification(event.notification().id()));
        }
    }
}
