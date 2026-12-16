package com.jobradar.notification.application.view;

import com.jobradar.notification.domain.Notification;
import java.time.Instant;
import java.util.UUID;

/** A notification as the web app shows it; {@code sentAt} is when it was created. */
public record NotificationView(UUID id, String kind, String title, String body, String deepLink, UUID postingId,
        Instant sentAt, Instant readAt) {

    public static NotificationView of(Notification n) {
        return new NotificationView(n.id(), n.kind().name(), n.title(), n.body(), n.link(), n.postingId(),
                n.createdAt(), n.readAt());
    }
}
