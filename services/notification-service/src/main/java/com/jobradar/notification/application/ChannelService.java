package com.jobradar.notification.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.application.port.WebPushKeys;
import com.jobradar.notification.application.view.ChannelView;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The settings page's channel list: add, change, remove and test where pushes go. */
@Service
public class ChannelService {

    private final SubscriptionRepository subscriptions;
    private final DeliveryDispatcher dispatcher;
    private final WebPushKeys webPushKeys;
    private final NotificationSettings settings;
    private final Clock clock;

    public ChannelService(SubscriptionRepository subscriptions, DeliveryDispatcher dispatcher, WebPushKeys webPushKeys,
            NotificationSettings settings, Clock clock) {
        this.subscriptions = subscriptions;
        this.dispatcher = dispatcher;
        this.webPushKeys = webPushKeys;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ChannelView> list(UUID userId) {
        return subscriptions.findByUserIdOrderByCreatedAtAsc(userId).stream().map(ChannelView::of).toList();
    }

    @Transactional
    public ChannelView add(UUID userId, NewChannel input) {
        Instant now = clock.instant();
        UUID id = UuidV7.next(clock);
        ChannelSubscription subscription = switch (input.kind()) {
            case NTFY -> ChannelSubscription.ntfy(id, userId, input.target(), input.enabled(), now);
            case EMAIL -> ChannelSubscription.email(id, userId, input.target(), input.enabled(), now);
            case WEB_PUSH -> webPush(id, userId, input, now);
            // A chat id typed into a form proves nothing; only the bot's /start <code> does.
            case TELEGRAM -> throw ApiException.badRequest("telegram-needs-binding", "Connect Telegram with the bot",
                    "Telegram chats are connected with POST /channels/telegram/bind and the link it returns.");
        };
        Optional<ChannelSubscription> existing =
                subscriptions.findByUserIdAndKindAndTarget(userId, subscription.kind(), subscription.target());
        if (existing.isPresent()) {
            if (subscription.kind() == ChannelKind.WEB_PUSH) {
                // The browser re-subscribes on every visit; the same endpoint simply turns back on.
                existing.get().setEnabled(true, now);
                return ChannelView.of(existing.get());
            }
            throw ApiException.conflict("channel-exists", "Channel already added",
                    "This " + subscription.kind() + " channel is already in your list.");
        }
        return ChannelView.of(subscriptions.save(subscription));
    }

    /** Changes the switch and, for ntfy, the topic. Other kinds keep their proven target. */
    @Transactional
    public ChannelView update(UUID userId, UUID channelId, String target, Boolean enabled) {
        ChannelSubscription subscription = find(userId, channelId);
        Instant now = clock.instant();
        // The web app sends the channel back as it was listed, with a push endpoint shown by its host only.
        if (target != null && !target.isBlank() && !target.strip().equals(subscription.displayTarget())) {
            subscription.retarget(target, now);
        }
        if (enabled != null) {
            subscription.setEnabled(enabled, now);
        }
        return ChannelView.of(subscriptions.save(subscription));
    }

    @Transactional
    public void delete(UUID userId, UUID channelId) {
        subscriptions.delete(find(userId, channelId));
    }

    /** Sends a test message right away, so the settings page can say whether the channel works. */
    @Transactional(readOnly = true)
    public void test(UUID userId, UUID channelId) {
        ChannelSubscription subscription = find(userId, channelId);
        try {
            dispatcher.sendTest(subscription);
        } catch (ChannelException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "channel-test-failed", "The test message did not arrive",
                    "Sending to your " + subscription.kind() + " channel failed: " + e.getMessage());
        }
    }

    public Optional<String> webPushPublicKey() {
        return webPushKeys.publicKey();
    }

    private ChannelSubscription webPush(UUID id, UUID userId, NewChannel input, Instant now) {
        if (webPushKeys.publicKey().isEmpty()) {
            throw ApiException.unavailable("web-push-disabled", "Web Push is not set up",
                    "This server has no VAPID keys, so browser notifications are off.");
        }
        ChannelSubscription subscription =
                ChannelSubscription.webPush(id, userId, input.target(), input.p256dh(), input.authSecret(), input.enabled(), now);
        String host = URI.create(subscription.target()).getHost();
        if (!settings.webPush().allows(host)) {
            // Otherwise anyone with an account could make this service POST to an address of their choice.
            throw ApiException.badRequest("push-service-not-allowed", "Unknown push service",
                    host + " is not a browser push service this server sends to.");
        }
        return subscription;
    }

    private ChannelSubscription find(UUID userId, UUID channelId) {
        return subscriptions.findByIdAndUserId(channelId, userId)
                .orElseThrow(() -> ApiException.notFound("Channel", channelId));
    }
}
