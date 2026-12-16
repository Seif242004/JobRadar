package com.jobradar.notification.infra.persistence;

import static com.jobradar.notification.infra.persistence.Sql.ts;

import com.jobradar.notification.application.port.PendingBatchStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPendingBatchStore implements PendingBatchStore {

    private final JdbcClient jdbc;

    JdbcPendingBatchStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void enqueue(UUID userId, UUID postingId, Double fitScore, Instant now) {
        jdbc.sql("""
                insert into pending_batch (user_id, posting_id, fit_score, queued_at) values (:user, :posting, :fit, :now)
                on conflict (user_id, posting_id) do nothing""")
                .param("user", userId).param("posting", postingId).param("fit", fitScore).param("now", ts(now))
                .update();
    }

    @Override
    public List<UUID> usersWithPending() {
        return jdbc.sql("select distinct user_id from pending_batch where batched_at is null")
                .query(UUID.class).list();
    }

    @Override
    public List<PendingItem> claim(UUID userId, Instant now) {
        // The update claims atomically (a second instance finds nothing left); the join drops postings
        // that were pushed on their own after they were queued, because they turned hot.
        return jdbc.sql("""
                with claimed as (
                    update pending_batch set batched_at = :now
                    where user_id = :user and batched_at is null
                    returning posting_id, fit_score)
                select c.posting_id, c.fit_score from claimed c
                left join alert_candidate a on a.user_id = :user and a.posting_id = c.posting_id
                where a.outcome is null or a.outcome not in ('APPLY_NOW', 'HOT_PUSH')
                order by c.fit_score desc nulls last, c.posting_id""")
                .param("now", ts(now)).param("user", userId)
                .query((rs, i) -> new PendingItem(rs.getObject("posting_id", UUID.class),
                        Sql.nullableDouble(rs, "fit_score")))
                .list();
    }
}
