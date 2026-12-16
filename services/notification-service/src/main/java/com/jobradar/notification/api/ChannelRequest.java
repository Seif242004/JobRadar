package com.jobradar.notification.api;

import com.jobradar.notification.application.NewChannel;
import com.jobradar.notification.domain.ChannelKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * POST /channels. For Web Push, {@code target} is the subscription's endpoint and {@code keys} are the
 * browser's {@code p256dh} and {@code auth} from {@code PushSubscription.toJSON()}.
 */
record ChannelRequest(
        @NotNull ChannelKind kind,
        @NotBlank(message = "Enter where to send notifications.") @Size(max = 2048) String target,
        Boolean enabled,
        @Valid Keys keys) {

    record Keys(@Size(max = 200) String p256dh, @Size(max = 100) String auth) {}

    NewChannel toNewChannel() {
        return new NewChannel(kind, target, enabled == null || enabled,
                keys == null ? null : keys.p256dh(), keys == null ? null : keys.auth());
    }
}
