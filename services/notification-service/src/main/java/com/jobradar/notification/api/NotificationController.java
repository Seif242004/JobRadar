package com.jobradar.notification.api;

import com.jobradar.notification.application.NotificationQueryService;
import com.jobradar.notification.application.view.NotificationPage;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** The bell: the caller's notifications, read state, and the live stream. */
@RestController
@RequestMapping("/notifications")
class NotificationController {

    record UnreadCount(long count) {}

    private final NotificationQueryService notifications;
    private final NotificationStreams streams;

    NotificationController(NotificationQueryService notifications, NotificationStreams streams) {
        this.notifications = notifications;
        this.streams = streams;
    }

    @GetMapping
    @Operation(summary = "Newest first, with the unread count; nextCursor is null on the last page")
    NotificationPage list(CurrentUser user, @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        return notifications.page(user.id(), unreadOnly, cursor, limit);
    }

    @GetMapping("/unread-count")
    UnreadCount unreadCount(CurrentUser user) {
        return new UnreadCount(notifications.unreadCount(user.id()));
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(CurrentUser user, @PathVariable UUID id) {
        notifications.markRead(user.id(), id);
    }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markAllRead(CurrentUser user) {
        notifications.markAllRead(user.id());
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Server-Sent Events: 'notification' events with the notification JSON, heartbeat comments")
    SseEmitter stream(CurrentUser user) {
        return streams.open(user.id());
    }
}
