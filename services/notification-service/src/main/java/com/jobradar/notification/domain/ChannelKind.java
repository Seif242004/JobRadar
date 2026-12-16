package com.jobradar.notification.domain;

/**
 * External channels a notification can travel on. In-app is not a channel kind: every notification
 * is stored as a row the web app lists, so the in-app "delivery" always happens.
 */
public enum ChannelKind {
    NTFY,
    TELEGRAM,
    EMAIL,
    WEB_PUSH
}
