package com.jobradar.notification.infra.persistence;

import static com.jobradar.notification.infra.persistence.Sql.ts;

import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.notification.application.port.ApplicationViewStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcApplicationViewStore implements ApplicationViewStore {

    private final JdbcClient jdbc;

    JdbcApplicationViewStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void upsertStatus(UUID applicationId, UUID userId, UUID postingId, ApplicationStatus status, Instant now) {
        jdbc.sql("""
                insert into application_view (application_id, user_id, posting_id, status, updated_at)
                values (:id, :user, :posting, :status, :now)
                on conflict (application_id) do update set
                    status = excluded.status, posting_id = coalesce(excluded.posting_id, application_view.posting_id),
                    updated_at = excluded.updated_at""")
                .param("id", applicationId).param("user", userId).param("posting", postingId)
                .param("status", status.name()).param("now", ts(now)).update();
    }

    @Override
    public void markSent(UUID applicationId, UUID userId, UUID postingId, Instant sentAt, Instant now) {
        // The first send time wins (the follow-up clock must not restart), and an application that is still
        // in the queue moves to SENT; a later status (an interview) is never pulled back.
        jdbc.sql("""
                insert into application_view (application_id, user_id, posting_id, status, sent_at, updated_at)
                values (:id, :user, :posting, 'SENT', :sentAt, :now)
                on conflict (application_id) do update set
                    sent_at = coalesce(application_view.sent_at, excluded.sent_at),
                    status = case when application_view.status in ('PROPOSED', 'APPROVED') then 'SENT'
                                  else application_view.status end,
                    updated_at = excluded.updated_at""")
                .param("id", applicationId).param("user", userId).param("posting", postingId)
                .param("sentAt", ts(sentAt)).param("now", ts(now)).update();
    }

    @Override
    public int countByStatus(UUID userId, ApplicationStatus status) {
        return jdbc.sql("select count(*) from application_view where user_id = :user and status = :status")
                .param("user", userId).param("status", status.name()).query(Integer.class).single();
    }

    @Override
    public List<TrackedApplication> findFollowUpsDue(UUID userId, Instant sentBefore) {
        return jdbc.sql("""
                select application_id, user_id, posting_id, status, sent_at from application_view
                where user_id = :user and status in ('SENT', 'APPLIED_MANUALLY') and sent_at <= :before
                  and follow_up_notified_at is null
                order by sent_at""")
                .param("user", userId).param("before", ts(sentBefore))
                .query((rs, i) -> new TrackedApplication(rs.getObject("application_id", UUID.class),
                        rs.getObject("user_id", UUID.class), rs.getObject("posting_id", UUID.class),
                        ApplicationStatus.valueOf(rs.getString("status")), Sql.instant(rs, "sent_at")))
                .list();
    }

    @Override
    public void markFollowUpNotified(UUID applicationId, Instant now) {
        jdbc.sql("update application_view set follow_up_notified_at = :now where application_id = :id")
                .param("now", ts(now)).param("id", applicationId).update();
    }
}
