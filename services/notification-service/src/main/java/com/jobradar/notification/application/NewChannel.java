package com.jobradar.notification.application;

import com.jobradar.notification.domain.ChannelKind;

/**
 * A channel the user adds from the settings page.
 *
 * @param target     ntfy topic, email address, or (Web Push) the subscription endpoint
 * @param p256dh     Web Push only: the browser's public key from {@code PushSubscription.getKey}
 * @param authSecret Web Push only: the browser's auth secret
 */
public record NewChannel(ChannelKind kind, String target, boolean enabled, String p256dh, String authSecret) {}
