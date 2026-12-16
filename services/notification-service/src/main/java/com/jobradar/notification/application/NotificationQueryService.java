package com.jobradar.notification.application;

import com.jobradar.notification.application.port.NotificationRepository;
import com.jobradar.notification.application.view.NotificationPage;
import com.jobradar.notification.application.view.NotificationView;
import com.jobradar.notification.domain.Notification;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The bell and the notification list: pages, the unread count, and marking as read. */
@Service
public class NotificationQueryService {

    private final NotificationRepository notifications;
    private final Clock clock;

    public NotificationQueryService(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    /**
     * Newest first. The cursor is the last id of the previous page: ids are UUIDv7, so "older than the
     * cursor" is "id less than the cursor" and a notification arriving mid-scroll never shifts a page.
     */
    @Transactional(readOnly = true)
    public NotificationPage page(UUID userId, boolean unreadOnly, String cursor, Integer requestedLimit) {
        int limit = CursorPage.limit(requestedLimit);
        UUID before = cursor == null || cursor.isBlank() ? null : decode(cursor);
        // One extra row tells whether another page exists without a count query.
        List<Notification> rows = notifications.findPage(userId, unreadOnly, before, limit + 1);
        boolean more = rows.size() > limit;
        List<NotificationView> items = rows.stream().limit(limit).map(NotificationView::of).toList();
        String next = more ? CursorPage.encode(items.getLast().id().toString()) : null;
        return new NotificationPage(items, next, notifications.countUnread(userId));
    }

    @Transactional(readOnly = true)
    public long unreadCount(UUID userId) {
        return notifications.countUnread(userId);
    }

    @Transactional
    public void markRead(UUID userId, UUID notificationId) {
        Notification notification = notifications.findByIdAndUserId(notificationId, userId)
                .orElseThrow(() -> ApiException.notFound("Notification", notificationId));
        notification.markRead(clock.instant());
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return notifications.markAllRead(userId, clock.instant());
    }

    private static UUID decode(String cursor) {
        try {
            return UUID.fromString(CursorPage.decode(cursor));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
        }
    }
}
