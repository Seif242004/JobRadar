package com.jobradar.notification.application.view;

import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import java.time.Instant;
import java.util.UUID;

/**
 * A channel subscription as the settings page shows it. Web Push keys are never returned, and a push
 * endpoint is shown only by its host.
 */
public record ChannelView(UUID id, ChannelKind kind, String target, boolean enabled, String disabledReason,
        Instant createdAt) {

    public static ChannelView of(ChannelSubscription s) {
        return new ChannelView(s.id(), s.kind(), s.displayTarget(), s.enabled(), s.disabledReason(), s.createdAt());
    }
}
