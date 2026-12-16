package com.jobradar.notification.infra.persistence;

import com.jobradar.notification.application.port.NotificationRepository;
import com.jobradar.notification.domain.Notification;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface JpaNotificationRepository extends Repository<Notification, UUID>, NotificationRepository {

    @Override
    default List<Notification> findPage(UUID userId, boolean unreadOnly, UUID before, int limit) {
        // Two queries rather than "(:before is null or n.id < :before)": a typed comparison the planner can
        // turn into an index range scan on (user_id, id desc).
        Limit max = Limit.of(limit);
        if (before == null) {
            return unreadOnly ? firstUnread(userId, max) : first(userId, max);
        }
        return unreadOnly ? unreadBefore(userId, before, max) : before(userId, before, max);
    }

    @Query("select n from Notification n where n.userId = :userId order by n.id desc")
    List<Notification> first(UUID userId, Limit limit);

    @Query("select n from Notification n where n.userId = :userId and n.readAt is null order by n.id desc")
    List<Notification> firstUnread(UUID userId, Limit limit);

    @Query("select n from Notification n where n.userId = :userId and n.id < :before order by n.id desc")
    List<Notification> before(UUID userId, UUID before, Limit limit);

    @Query("""
            select n from Notification n
            where n.userId = :userId and n.readAt is null and n.id < :before order by n.id desc""")
    List<Notification> unreadBefore(UUID userId, UUID before, Limit limit);

    @Override
    @Query("select count(n) from Notification n where n.userId = :userId and n.readAt is null")
    long countUnread(UUID userId);

    @Override
    @Query("select count(n) from Notification n where n.userId = :userId and n.pushed = true and n.createdAt >= :since")
    long countPushedSince(UUID userId, Instant since);

    @Override
    @Modifying(clearAutomatically = true)
    @Query("update Notification n set n.readAt = :now where n.userId = :userId and n.readAt is null")
    int markAllRead(UUID userId, Instant now);
}
