package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.SendLedger;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Plain SQL because the guard must be one statement: {@code insert ... on conflict do update ... where}
 * claims a fresh row or a FAILED one, and returns nothing to every other caller. With the primary key on
 * {@code application_id}, PostgreSQL serialises concurrent claims on the same row.
 */
@Repository
class JdbcSendLedger implements SendLedger {

    private final JdbcClient jdbc;

    JdbcSendLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Claim claim(UUID applicationId, UUID userId, String sender, Instant now) {
        int claimed = jdbc.sql("""
                insert into application_send (application_id, user_id, state, attempts, sender, started_at)
                values (:id, :userId, 'IN_FLIGHT', 1, :sender, :now)
                on conflict (application_id) do update
                   set state = 'IN_FLIGHT', attempts = application_send.attempts + 1, sender = excluded.sender,
                       started_at = excluded.started_at, finished_at = null, error = null
                 where application_send.state = 'FAILED'
                """)
                .param("id", applicationId).param("userId", userId).param("sender", sender)
                .param("now", Timestamp.from(now))
                .update();
        if (claimed == 1) {
            return Claim.CLAIMED;
        }
        return switch (state(applicationId).orElse(State.IN_FLIGHT)) {
            case SENT -> Claim.ALREADY_SENT;
            case UNCERTAIN -> Claim.UNCERTAIN;
            case IN_FLIGHT, FAILED -> Claim.IN_FLIGHT;
        };
    }

    @Override
    public void markSent(UUID applicationId, String messageId, Instant now) {
        finish(applicationId, State.SENT, messageId, null, now);
    }

    @Override
    public void markFailed(UUID applicationId, String error, Instant now) {
        finish(applicationId, State.FAILED, null, error, now);
    }

    @Override
    public void markUncertain(UUID applicationId, String error, Instant now) {
        finish(applicationId, State.UNCERTAIN, null, error, now);
    }

    @Override
    public void confirmSent(UUID applicationId, Instant now) {
        jdbc.sql("""
                update application_send set state = 'SENT', finished_at = :now, error = 'confirmed by the user'
                where application_id = :id and state = 'UNCERTAIN'
                """)
                .param("id", applicationId).param("now", Timestamp.from(now)).update();
    }

    private void finish(UUID applicationId, State state, String messageId, String error, Instant now) {
        // Only an in-flight attempt can finish; a late answer can never overwrite SENT.
        jdbc.sql("""
                update application_send set state = :state, message_id = :messageId, error = :error, finished_at = :now
                where application_id = :id and state = 'IN_FLIGHT'
                """)
                .param("id", applicationId).param("state", state.name()).param("messageId", messageId)
                .param("error", error).param("now", Timestamp.from(now))
                .update();
    }

    @Override
    public Optional<State> state(UUID applicationId) {
        return jdbc.sql("select state from application_send where application_id = :id")
                .param("id", applicationId)
                .query(String.class)
                .optional()
                .map(State::valueOf);
    }

    @Override
    public int expireInFlight(Instant before, Instant now) {
        return jdbc.sql("""
                update application_send
                   set state = 'UNCERTAIN', finished_at = :now, error = 'the send did not finish'
                 where state = 'IN_FLIGHT' and started_at < :before
                """)
                .param("before", Timestamp.from(before)).param("now", Timestamp.from(now))
                .update();
    }

    @Override
    public void deleteByUserId(UUID userId) {
        jdbc.sql("delete from application_send where user_id = :userId").param("userId", userId).update();
    }
}
