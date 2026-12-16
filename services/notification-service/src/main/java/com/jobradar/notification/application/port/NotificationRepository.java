package com.jobradar.notification.application.port;

import com.jobradar.notification.domain.Notification;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Notification rows. Pages are keyset-paginated on the UUIDv7 id, which sorts by creation time, so a
 * notification arriving while the user scrolls never shifts a page.
 */
public interface NotificationRepository {

    /** Flushes at once: delivery rows inserted right after reference the notification. */
    Notification saveAndFlush(Notification notification);

    Optional<Notification> findById(UUID id);

    Optional<Notification> findByIdAndUserId(UUID id, UUID userId);

    boolean existsByUserIdAndDedupeKey(UUID userId, String dedupeKey);

    /** Newest first, strictly older than {@code before} when it is set. */
    List<Notification> findPage(UUID userId, boolean unreadOnly, UUID before, int limit);

    long countUnread(UUID userId);

    /** Pushes of cap-counting kinds since {@code since}; the daily cap compares against this. */
    long countPushedSince(UUID userId, Instant since);

    int markAllRead(UUID userId, Instant now);
}
