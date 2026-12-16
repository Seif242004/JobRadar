package com.jobradar.notification.infra.persistence;

import com.jobradar.notification.application.port.UserDataEraser;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Right to erasure: every table that holds a user id, children first. */
@Repository
class JdbcUserDataEraser implements UserDataEraser {

    /** Fixed table names, never user input. Deliveries go with their notifications (on delete cascade). */
    private static final List<String> TABLES = List.of("notification", "channel_subscription", "telegram_binding",
            "pending_batch", "alert_candidate", "digest_run", "application_view", "notification_preference");

    private final JdbcClient jdbc;

    JdbcUserDataEraser(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int erase(UUID userId) {
        int rows = 0;
        for (String table : TABLES) {
            rows += jdbc.sql("delete from " + table + " where user_id = :user").param("user", userId).update();
        }
        return rows;
    }
}
