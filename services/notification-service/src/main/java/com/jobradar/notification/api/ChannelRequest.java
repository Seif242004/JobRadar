package com.jobradar.notification.api;

import com.jobradar.notification.application.NewChannel;
import com.jobradar.notification.domain.ChannelKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Objects;

/**
 * POST /channels. For Web Push, {@code target} is the subscription's endpoint and {@code keys} are the
 * browser's {@code p256dh} and {@code auth} from {@code PushSubscription.toJSON()}.
 */
record ChannelRequest(
        @NotNull ChannelKind kind,
        @NotBlank(message = "Enter where to send notifications.") @Size(max = 2048) String target,
        Boolean enabled,
        @Valid Keys keys) {

    record Keys(@Size(max = 200) String p256dh, @Size(max = 100) String auth) {

        static final Keys NONE = new Keys(null, null);
    }

    NewChannel toNewChannel() {
        // Channels other than Web Push send no keys; both values are then null.
        Keys pushKeys = Objects.requireNonNullElse(keys, Keys.NONE);
        return new NewChannel(kind, target, enabled == null || enabled, pushKeys.p256dh(), pushKeys.auth());
    }
}
