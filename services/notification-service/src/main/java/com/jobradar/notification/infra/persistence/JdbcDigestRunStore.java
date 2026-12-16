package com.jobradar.notification.infra.persistence;

import static com.jobradar.notification.infra.persistence.Sql.ts;

import com.jobradar.notification.application.port.DigestRunStore;
import com.jobradar.notification.domain.DigestSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDigestRunStore implements DigestRunStore {

    private final JdbcClient jdbc;

    JdbcDigestRunStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<DigestRun> lastRun(UUID userId) {
        return jdbc.sql("select day, started_at from digest_run where user_id = :user order by day desc limit 1")
                .param("user", userId)
                .query((rs, i) -> new DigestRun(rs.getObject("day", LocalDate.class), Sql.instant(rs, "started_at")))
                .optional();
    }

    @Override
    public boolean tryStart(UUID userId, LocalDate day, Instant now) {
        return jdbc.sql("""
                insert into digest_run (user_id, day, started_at) values (:user, :day, :now)
                on conflict (user_id, day) do nothing""")
                .param("user", userId).param("day", day).param("now", ts(now)).update() == 1;
    }

    @Override
    public void finish(UUID userId, LocalDate day, DigestSummary summary, UUID notificationId) {
        jdbc.sql("""
                update digest_run set sent_at = case when cast(:notification as uuid) is null then null else now() end,
                    notification_id = cast(:notification as uuid), new_hot = :hot, new_warm = :warm,
                    pending_approvals = :pending, follow_ups_due = :followUps
                where user_id = :user and day = :day""")
                .param("notification", notificationId).param("hot", summary.newHot()).param("warm", summary.newWarm())
                .param("pending", summary.pendingApprovals()).param("followUps", summary.followUpsDue())
                .param("user", userId).param("day", day).update();
    }
}
