package com.jobradar.notification.infra.persistence;

import static com.jobradar.notification.infra.persistence.Sql.ts;

import com.jobradar.contracts.events.Band;
import com.jobradar.notification.application.port.AlertCandidateStore;
import com.jobradar.notification.domain.AlertCandidate;
import com.jobradar.notification.domain.AlertOutcome;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The correlation table is written with upserts (both events race to create the row), which is plain
 * SQL's job rather than an entity's.
 */
@Repository
class JdbcAlertCandidateStore implements AlertCandidateStore {

    private static final String COLUMNS = """
            user_id, posting_id, band, eligible, fit_score, posted_at, first_scored_at, cv_version_id, ats_score,
            outcome""";

    private final JdbcClient jdbc;

    JdbcAlertCandidateStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public AlertCandidate recordMatch(UUID userId, UUID postingId, Band band, boolean eligible, Double fitScore,
            Instant postedAt, Instant now) {
        // A re-score updates band and fit, but the posting's age and the first score time stay put, so a
        // re-score can neither make an old posting "fresh" nor restart the wait for the CV.
        return jdbc.sql("""
                insert into alert_candidate (user_id, posting_id, band, eligible, fit_score, posted_at, first_scored_at,
                                             updated_at)
                values (:user, :posting, :band, :eligible, :fit, :postedAt, :now, :now)
                on conflict (user_id, posting_id) do update set
                    band = excluded.band, eligible = excluded.eligible, fit_score = excluded.fit_score,
                    posted_at = coalesce(alert_candidate.posted_at, excluded.posted_at),
                    first_scored_at = coalesce(alert_candidate.first_scored_at, excluded.first_scored_at),
                    updated_at = excluded.updated_at
                returning\s""" + COLUMNS)
                .param("user", userId).param("posting", postingId).param("band", band == null ? null : band.name())
                .param("eligible", eligible).param("fit", fitScore).param("postedAt", ts(postedAt))
                .param("now", ts(now))
                .query(JdbcAlertCandidateStore::map).single();
    }

    @Override
    public AlertCandidate recordCv(UUID userId, UUID postingId, UUID cvVersionId, double atsScore, Instant now) {
        return jdbc.sql("""
                insert into alert_candidate (user_id, posting_id, cv_version_id, ats_score, updated_at)
                values (:user, :posting, :cv, :ats, :now)
                on conflict (user_id, posting_id) do update set
                    cv_version_id = excluded.cv_version_id, ats_score = excluded.ats_score,
                    updated_at = excluded.updated_at
                returning\s""" + COLUMNS)
                .param("user", userId).param("posting", postingId).param("cv", cvVersionId).param("ats", atsScore)
                .param("now", ts(now))
                .query(JdbcAlertCandidateStore::map).single();
    }

    @Override
    public void markOutcome(UUID userId, UUID postingId, AlertOutcome outcome, Instant now) {
        jdbc.sql("""
                update alert_candidate set outcome = :outcome, recheck_at = null, updated_at = :now
                where user_id = :user and posting_id = :posting""")
                .param("outcome", outcome.name()).param("now", ts(now))
                .param("user", userId).param("posting", postingId).update();
    }

    @Override
    public void recheckAt(UUID userId, UUID postingId, Instant at) {
        jdbc.sql("update alert_candidate set recheck_at = :at where user_id = :user and posting_id = :posting")
                .param("at", ts(at)).param("user", userId).param("posting", postingId).update();
    }

    @Override
    public List<AlertCandidate> claimDueForRecheck(Instant now, Duration lease, int limit) {
        // skip locked: two instances never claim the same row; the lease makes a failed recheck come back.
        return jdbc.sql("""
                update alert_candidate a set recheck_at = :leaseUntil
                from (select user_id, posting_id from alert_candidate
                      where recheck_at <= :now order by recheck_at limit :limit for update skip locked) due
                where a.user_id = due.user_id and a.posting_id = due.posting_id
                returning a.user_id, a.posting_id, a.band, a.eligible, a.fit_score, a.posted_at, a.first_scored_at,
                          a.cv_version_id, a.ats_score, a.outcome""")
                .param("leaseUntil", ts(now.plus(lease))).param("now", ts(now)).param("limit", limit)
                .query(JdbcAlertCandidateStore::map).list();
    }

    @Override
    public int countNew(UUID userId, Band band, Instant since) {
        return jdbc.sql("""
                select count(*) from alert_candidate
                where user_id = :user and band = :band and eligible and first_scored_at >= :since""")
                .param("user", userId).param("band", band.name()).param("since", ts(since))
                .query(Integer.class).single();
    }

    @Override
    public int purgeOlderThan(Instant cutoff) {
        return jdbc.sql("delete from alert_candidate where updated_at < :cutoff and recheck_at is null")
                .param("cutoff", ts(cutoff)).update();
    }

    private static AlertCandidate map(ResultSet rs, int row) throws SQLException {
        String band = rs.getString("band");
        String outcome = rs.getString("outcome");
        return new AlertCandidate(
                rs.getObject("user_id", UUID.class),
                rs.getObject("posting_id", UUID.class),
                band == null ? null : Band.valueOf(band),
                rs.getBoolean("eligible"),
                Sql.nullableDouble(rs, "fit_score"),
                Sql.instant(rs, "posted_at"),
                Sql.instant(rs, "first_scored_at"),
                rs.getObject("cv_version_id", UUID.class),
                Sql.nullableDouble(rs, "ats_score"),
                outcome == null ? null : AlertOutcome.valueOf(outcome));
    }
}
