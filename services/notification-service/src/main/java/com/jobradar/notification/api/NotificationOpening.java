package com.jobradar.notification.api;

import com.jobradar.notification.application.NotificationQueryService;
import com.jobradar.starter.web.OpeningPart;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The first page of {@code GET /notifications} as part of opening the app. */
@Component
class NotificationOpening implements OpeningPart {

    /** As many as the web app asks for at a time. */
    static final int LIMIT = 30;

    private final NotificationQueryService notifications;

    NotificationOpening(NotificationQueryService notifications) {
        this.notifications = notifications;
    }

    @Override
    public String name() {
        return "notifications";
    }

    @Override
    public Map<String, Object> read(Request request) {
        return Map.of("notifications", notifications.page(request.userId(), false, null, LIMIT));
    }
}
