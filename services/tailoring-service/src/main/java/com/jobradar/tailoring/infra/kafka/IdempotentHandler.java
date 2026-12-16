package com.jobradar.tailoring.infra.kafka;

import com.jobradar.starter.events.IdempotentConsumer;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs an event's handler once per event ID.
 *
 * <p>Tailoring calls three services and renders PDFs; holding one database transaction open across
 * all of that would pin a connection for a minute. So the event is marked processed only after the
 * work succeeded: a crash half-way means the event is redelivered. That is safe because the work
 * itself is idempotent per (user, posting): auto-tailoring skips a posting that already has a live
 * CV version, and erasure deletes what is there.
 */
@Component
class IdempotentHandler {

    private final JdbcClient jdbc;
    private final IdempotentConsumer idempotent;
    private final TransactionTemplate tx;

    IdempotentHandler(JdbcClient jdbc, IdempotentConsumer idempotent, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.idempotent = idempotent;
        this.tx = tx;
    }

    /** @return false when the event had already been processed */
    boolean runOnce(UUID eventId, Runnable work) {
        if (processed(eventId)) {
            return false;
        }
        work.run();
        tx.executeWithoutResult(status -> idempotent.firstDelivery(eventId));
        return true;
    }

    private boolean processed(UUID eventId) {
        return jdbc.sql("select exists (select 1 from processed_event where event_id = :id)")
                .param("id", eventId)
                .query(Boolean.class)
                .single();
    }
}
