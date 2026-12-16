package com.jobradar.lite;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The scheduled refresh ({@code JOBRADAR_MODE=refresh}): ingestion's dispatcher starts every source that is
 * due, and this waits until the pass is over: no source run still going and no outbox event left to
 * deliver in any service (so matching, tailoring and notifications have caught up). Then the job exits,
 * or at the latest when its time budget runs out; anything unfinished stays in the database and the next
 * pass, or the web host when it wakes, carries on from there.
 */
final class RefreshPass {

    private static final Logger log = LoggerFactory.getLogger(RefreshPass.class);
    private static final Duration WARM_UP = Duration.ofSeconds(45);
    private static final Duration POLL = Duration.ofSeconds(10);
    private static final int QUIET_POLLS = 3;

    private final LiteSettings settings;

    RefreshPass(LiteSettings settings) {
        this.settings = settings;
    }

    /** @return the process exit code: 0 when the pass finished, 0 too when the budget ran out (logged) */
    int awaitQuiet() throws InterruptedException {
        Instant deadline = Instant.now().plus(settings.refreshBudget());
        Thread.sleep(WARM_UP.toMillis());
        int quiet = 0;
        while (Instant.now().isBefore(deadline)) {
            try {
                Counts counts = counts();
                log.info("Refresh: {} source run(s) going, {} event(s) to deliver, {}", counts.running(),
                        counts.undelivered(), Memory.report());
                quiet = counts.running() == 0 && counts.undelivered() == 0 ? quiet + 1 : 0;
                if (quiet >= QUIET_POLLS) {
                    log.info("Refresh finished: {} posting(s) seen in the last hour", counts.recentPostings());
                    return 0;
                }
            } catch (SQLException e) {
                log.warn("Refresh: could not read progress: {}", e.getMessage());
            }
            Thread.sleep(POLL.toMillis());
        }
        log.warn("Refresh stopped at its {} budget; the next pass carries on", settings.refreshBudget());
        return 0;
    }

    record Counts(long running, long undelivered, long recentPostings) {
    }

    Counts counts() throws SQLException {
        try (Connection c = DriverManager.getConnection(settings.jdbcUrl(), settings.dbUser(), settings.dbPassword());
                Statement s = c.createStatement()) {
            long running = single(s, "select count(*) from ingestion.source_run where status = 'RUNNING'");
            long undelivered = 0;
            for (LiteLauncher.Service service : LiteLauncher.SERVICES) {
                if (exists(s, service.schema(), "event_publication")) {
                    undelivered += single(s, "select count(*) from " + service.schema()
                            + ".event_publication where completion_date is null"
                            + " and publication_date > now() - interval '30 minutes'");
                }
            }
            long recent = exists(s, "ingestion", "posting")
                    ? single(s, "select count(*) from ingestion.posting where last_seen_at > now() - interval '1 hour'")
                    : 0;
            return new Counts(running, undelivered, recent);
        }
    }

    private static boolean exists(Statement s, String schema, String table) throws SQLException {
        try (ResultSet rs = s.executeQuery("select to_regclass('" + schema + "." + table + "') is not null")) {
            return rs.next() && rs.getBoolean(1);
        }
    }

    private static long single(Statement s, String sql) throws SQLException {
        try (ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }
}
