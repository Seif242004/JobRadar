package com.jobradar.notification.infra.persistence;

import static com.jobradar.notification.infra.persistence.Sql.ts;

import com.jobradar.notification.application.port.DeliveryStore;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.NotificationKind;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Delivery rows are a small work queue. A claim is one conditional UPDATE, so whichever of the
 * after-commit dispatch, the retry poller or another instance gets there first sends the row, and the
 * others see nothing to do. A claim is a lease: if its dispatcher dies mid-send, the row is due again
 * when the lease runs out.
 */
@Repository
class JdbcDeliveryStore implements DeliveryStore {

    private static final String DUE = """
            ((status = 'PENDING' and next_attempt_at <= :now) or (status = 'SENDING' and lease_until <= :now))""";

    private final JdbcClient jdbc;

    JdbcDeliveryStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertAll(List<NewDelivery> deliveries) {
        for (NewDelivery d : deliveries) {
            jdbc.sql("""
                    insert into delivery (id, notification_id, user_id, subscription_id, channel, status,
                                          next_attempt_at, created_at, updated_at)
                    values (:id, :notification, :user, :subscription, :channel, 'PENDING', :notBefore, :notBefore,
                            :notBefore)""")
                    .param("id", d.id()).param("notification", d.notificationId()).param("user", d.userId())
                    .param("subscription", d.subscriptionId()).param("channel", d.channel().name())
                    .param("notBefore", ts(d.notBefore())).update();
        }
    }

    @Override
    public List<UUID> findDue(Instant now, int limit) {
        return jdbc.sql("select id from delivery where " + DUE + " order by next_attempt_at limit :limit")
                .param("now", ts(now)).param("limit", limit).query(UUID.class).list();
    }

    @Override
    public List<UUID> findDueForNotification(UUID notificationId, Instant now) {
        return jdbc.sql("select id from delivery where notification_id = :notification and " + DUE)
                .param("notification", notificationId).param("now", ts(now)).query(UUID.class).list();
    }

    @Override
    public Optional<DeliveryJob> claim(UUID deliveryId, Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                with claimed as (
                    update delivery set status = 'SENDING', attempts = attempts + 1, lease_until = :lease,
                                        updated_at = :now
                    where id = :id and %s
                    returning id, notification_id, user_id, subscription_id, channel, attempts)
                select c.id, c.notification_id, c.user_id, c.subscription_id, c.channel, c.attempts,
                       s.target, s.p256dh, s.auth_secret, coalesce(s.enabled, false) as subscription_active,
                       p.ntfy_enabled, p.telegram_enabled, p.email_enabled, p.web_push_enabled,
                       n.kind, n.title, n.body, n.link
                from claimed c
                join notification n on n.id = c.notification_id
                left join channel_subscription s on s.id = c.subscription_id
                left join notification_preference p on p.user_id = c.user_id""".formatted(DUE))
                .param("lease", ts(leaseUntil)).param("now", ts(now)).param("id", deliveryId)
                .query(JdbcDeliveryStore::job).optional();
    }

    @Override
    public void markSent(UUID deliveryId, Instant now) {
        jdbc.sql("""
                update delivery set status = 'SENT', sent_at = :now, lease_until = null, last_error = null,
                                    updated_at = :now
                where id = :id""")
                .param("now", ts(now)).param("id", deliveryId).update();
    }

    @Override
    public void markRetry(UUID deliveryId, String error, Instant nextAttemptAt) {
        jdbc.sql("""
                update delivery set status = 'PENDING', next_attempt_at = :next, lease_until = null,
                                    last_error = :error, updated_at = now()
                where id = :id""")
                .param("next", ts(nextAttemptAt)).param("error", error).param("id", deliveryId).update();
    }

    @Override
    public void markFailed(UUID deliveryId, String error, Instant now) {
        finish(deliveryId, "FAILED", error, now);
    }

    @Override
    public void markSkipped(UUID deliveryId, String reason, Instant now) {
        finish(deliveryId, "SKIPPED", reason, now);
    }

    @Override
    public void disableSubscription(UUID subscriptionId, String reason, Instant now) {
        jdbc.sql("""
                update channel_subscription set enabled = false, disabled_reason = :reason, updated_at = :now,
                                                version = version + 1
                where id = :id""")
                .param("reason", reason).param("now", ts(now)).param("id", subscriptionId).update();
    }

    private void finish(UUID deliveryId, String status, String error, Instant now) {
        jdbc.sql("""
                update delivery set status = :status, last_error = :error, lease_until = null, updated_at = :now
                where id = :id""")
                .param("status", status).param("error", error).param("now", ts(now)).param("id", deliveryId).update();
    }

    private static DeliveryJob job(ResultSet rs, int row) throws SQLException {
        ChannelKind channel = ChannelKind.valueOf(rs.getString("channel"));
        return new DeliveryJob(
                rs.getObject("id", UUID.class),
                rs.getObject("notification_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                channel,
                rs.getInt("attempts"),
                rs.getObject("subscription_id", UUID.class),
                rs.getString("target"),
                rs.getString("p256dh"),
                rs.getString("auth_secret"),
                rs.getBoolean("subscription_active"),
                channelEnabled(rs, channel),
                NotificationKind.valueOf(rs.getString("kind")),
                rs.getString("title"),
                rs.getString("body"),
                rs.getString("link"));
    }

    /** The user's per-channel switch at send time; no preference row yet means the defaults (all on). */
    private static boolean channelEnabled(ResultSet rs, ChannelKind channel) throws SQLException {
        String column = switch (channel) {
            case NTFY -> "ntfy_enabled";
            case TELEGRAM -> "telegram_enabled";
            case EMAIL -> "email_enabled";
            case WEB_PUSH -> "web_push_enabled";
        };
        boolean value = rs.getBoolean(column);
        return rs.wasNull() || value;
    }
}
