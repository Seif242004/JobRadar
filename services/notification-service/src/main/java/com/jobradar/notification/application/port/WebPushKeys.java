package com.jobradar.notification.application.port;

import java.util.Optional;

/** The VAPID public key the browser needs to subscribe; empty when Web Push is not configured. */
public interface WebPushKeys {

    Optional<String> publicKey();
}
