package com.jobradar.lite;

import java.lang.management.ManagementFactory;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The scheduled refresh ({@code JOBRADAR_MODE=refresh}): ingestion's dispatcher starts every source that is
 * due, and this waits until the pass is over: no source run still going, no recent outbox event left to
 * deliver in any service (so matching, tailoring and notifications have caught up) and the catch-up on
 * older events ({@link CatchUp}) done for this pass. Events that failed are sent once more. Then the job exits,
 * or at the latest when its time budget runs out; anything unfinished stays in the database and the next
 * pass, or the web host when it wakes, carries on from there.
 */
final class RefreshPass {

    private static final Logger log = LoggerFactory.getLogger(RefreshPass.class);
    private static final Duration WARM_UP = Duration.ofSeconds(45);
    private static final Duration POLL = Duration.ofSeconds(10);
    private static final int QUIET_POLLS = 3;
    /**
     * Source runs count as this pass's only when they started after this process did (less a minute for
     * clock drift). A pass that ran out of budget leaves its unfinished runs marked RUNNING for good; on
     * 2026-12-22 39 of them made every later pass wait its whole budget and then start the next pass two
     * minutes later, about three passes an hour instead of one, each reading the database again.
     */
    static final Duration CLOCK_MARGIN = Duration.ofMinutes(1);

    private final LiteSettings settings;
    /**
     * One connection for the whole pass's progress reads. Opening a new one every poll cost a TLS
     * handshake and a pooler sign-in each time, about 80 per pass, all of it counted as egress.
     */
    private Connection connection;

    RefreshPass(LiteSettings settings) {
        this.settings = settings;
    }

    /** What to do after a progress read. */
    enum Step { WAIT, RETRY, FINISH }

    /**
     * Decides when a pass is over: after {@link #QUIET_POLLS} reads in a row with no source going and nothing
     * waiting on the bus. Events still undelivered by then have failed and nothing in this process would send
     * them again, so they get one more round; what fails twice waits for the next pass. On 2026-12-25 five
     * such events held a finished pass for its whole budget and then started another two minutes later.
     */
    static final class Progress {
        private int quiet;
        private boolean retried;

        Step after(Counts counts, boolean busIdle) {
            quiet = counts.running() == 0 && busIdle ? quiet + 1 : 0;
            if (quiet < QUIET_POLLS) {
                return Step.WAIT;
            }
            if (counts.undelivered() > 0 && !retried) {
                retried = true;
                quiet = 0;
                return Step.RETRY;
            }
            return Step.FINISH;
        }
    }

    /**
     * @param caughtUp   whether the older events have had their turn and the bus is idle
     * @param retryFailed sends every undelivered event once more
     * @return the process exit code: 0 when the pass finished, 0 too when the budget ran out (logged)
     */
    int awaitQuiet(BooleanSupplier caughtUp, Runnable retryFailed) throws InterruptedException {
        Instant deadline = Instant.now().plus(settings.refreshBudget());
        Instant passStart = Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime())
                .minus(CLOCK_MARGIN);
        Thread.sleep(WARM_UP.toMillis());
        Progress progress = new Progress();
        while (Instant.now().isBefore(deadline)) {
            try {
                Counts counts = counts(passStart);
                boolean olderDone = caughtUp.getAsBoolean();
                log.info("Refresh: {} source run(s) going, {} event(s) to deliver, older events {}, {}",
                        counts.running(), counts.undelivered(), olderDone ? "done" : "going", Memory.report());
                Step step = progress.after(counts, olderDone);
                if (step == Step.RETRY) {
                    log.info("Refresh: {} event(s) failed, sending them once more", counts.undelivered());
                    retryFailed.run();
                } else if (step == Step.FINISH) {
                    log.info("Refresh finished: {} posting(s) seen in the last hour, {} event(s) left for the "
                            + "next pass", counts.recentPostings(), counts.undelivered());
                    return 0;
                }
            } catch (SQLException e) {
                log.warn("Refresh: could not read progress: {}", e.getMessage());
                closeConnection();
            }
            Thread.sleep(POLL.toMillis());
        }
        log.warn("Refresh stopped at its {} budget; the next pass carries on", settings.refreshBudget());
        return 0;
    }

    /** Closes the progress connection; the launcher calls this when the pass ends. */
    void closeConnection() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                // Closing a broken connection: nothing to do.
            }
            connection = null;
        }
    }

    private Connection connection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            // Timeouts so a full connection pool can't hold the pass past its budget: a progress read that
            // can't get a connection fails, is logged, and the loop goes on to its deadline.
            Properties props = new Properties();
            props.setProperty("user", settings.dbUser());
            props.setProperty("password", settings.dbPassword());
            props.setProperty("connectTimeout", "10");
            props.setProperty("loginTimeout", "15");
            props.setProperty("socketTimeout", "30");
            props.setProperty("ApplicationName", "jobradar-refresh-progress");
            connection = DriverManager.getConnection(settings.jdbcUrl(), props);
        }
        return connection;
    }


    record Counts(long running, long undelivered, long recentPostings) {
    }

    static final String RUNNING_SINCE =
            "select count(*) from ingestion.source_run where status = 'RUNNING' and started_at >= ?";

    /**
     * This pass's undelivered events across every service's outbox. Older ones are {@link CatchUp}'s: it sends
     * a limited number per pass, and counting the rest kept a pass waiting for its whole time budget. One
     * parameterised query: the schema names go in as an array and PostgreSQL quotes them itself
     * ({@code format('%I')}), so no SQL is built in Java.
     */
    static final String UNDELIVERED = """
            select coalesce(sum((xpath('/row/c/text()', query_to_xml(format(
                       'select count(*) as c from %I.event_publication where completion_date is null'
                       || ' and publication_date >= %L', schema_name, ?::timestamptz),
                     false, true, '')))[1]::text::bigint), 0)
              from unnest(?::text[]) as schema_name
             where to_regclass(format('%I.event_publication', schema_name)) is not null
            """;

    Counts counts(Instant passStart) throws SQLException {
        Connection c = connection();
        long running = 0;
        if (exists(c, "ingestion.source_run")) {
            try (PreparedStatement ps = c.prepareStatement(RUNNING_SINCE)) {
                ps.setTimestamp(1, Timestamp.from(passStart));
                running = single(ps);
            }
        }
        long undelivered;
        try (PreparedStatement ps = c.prepareStatement(UNDELIVERED)) {
            String[] schemas = LiteLauncher.SERVICES.stream().map(LiteLauncher.Service::schema)
                    .toArray(String[]::new);
            ps.setTimestamp(1, Timestamp.from(passStart));
            ps.setArray(2, c.createArrayOf("text", schemas));
            undelivered = single(ps);
        }
        long recent = exists(c, "ingestion.posting")
                ? single(c, "select count(*) from ingestion.posting where last_seen_at > now() - interval '1 hour'")
                : 0;
        return new Counts(running, undelivered, recent);
    }

    private static boolean exists(Connection c, String qualifiedTable) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select to_regclass(?) is not null")) {
            ps.setString(1, qualifiedTable);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    private static long single(Connection c, String constantSql) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(constantSql)) {
            return single(ps);
        }
    }

    private static long single(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }
}
