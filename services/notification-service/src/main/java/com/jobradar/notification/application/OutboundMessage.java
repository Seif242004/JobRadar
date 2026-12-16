package com.jobradar.notification.application;

import com.jobradar.notification.domain.NotificationKind;
import java.net.URI;
import java.util.UUID;

/**
 * A notification rendered for an external channel.
 *
 * @param notificationId null for a channel test
 * @param url            absolute link into the web app
 */
public record OutboundMessage(UUID notificationId, NotificationKind kind, String title, String body, URI url) {

    /** Apply-now alerts are urgent; everything else is normal priority. */
    public boolean urgent() {
        return kind == NotificationKind.APPLY_NOW;
    }

    /** Body, or the title when there is no body (some channels need a non-empty message). */
    public String bodyOrTitle() {
        return body == null || body.isBlank() ? title : body;
    }
}
