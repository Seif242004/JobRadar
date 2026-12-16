package com.jobradar.notification.application.port;

import com.jobradar.notification.application.view.NotificationView;
import java.util.UUID;

/** Pushes new in-app notifications to the user's open web app tabs (best effort). */
public interface LiveFeed {

    void publish(UUID userId, NotificationView notification);

    void disconnect(UUID userId);
}
