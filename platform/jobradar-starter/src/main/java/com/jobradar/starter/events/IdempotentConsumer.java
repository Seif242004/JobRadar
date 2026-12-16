package com.jobradar.starter.events;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * At-least-once delivery means a consumer can see the same event twice. Call
 * {@link #firstDelivery(UUID)} inside the consumer's transaction: it records the event ID and returns
 * false for a duplicate, so the handler can skip it. Needs the {@code processed_event} table
 * (every consuming service's first Flyway migration creates it).
 */
public class IdempotentConsumer {

    private final JdbcClient jdbc;

    public IdempotentConsumer(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean firstDelivery(UUID eventId) {
        int inserted = jdbc.sql("""
                insert into processed_event (event_id, processed_at) values (:id, now())
                on conflict (event_id) do nothing
                """)
                .param("id", eventId)
                .update();
        return inserted == 1;
    }
}
