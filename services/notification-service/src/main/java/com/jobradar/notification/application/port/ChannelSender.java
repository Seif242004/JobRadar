package com.jobradar.notification.application.port;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.domain.ChannelKind;

/** One external channel. Implementations never block other channels: each delivery is sent on its own. */
public interface ChannelSender {

    ChannelKind kind();

    /** False when the server lacks the channel's configuration (no bot token, no VAPID keys). */
    boolean configured();

    void send(OutboundMessage message, Destination destination) throws ChannelException;

    /**
     * @param target     topic, chat id, address or push endpoint
     * @param p256dh     Web Push only
     * @param authSecret Web Push only
     */
    record Destination(String target, String p256dh, String authSecret) {

        public static Destination of(String target) {
            return new Destination(target, null, null);
        }
    }
}
