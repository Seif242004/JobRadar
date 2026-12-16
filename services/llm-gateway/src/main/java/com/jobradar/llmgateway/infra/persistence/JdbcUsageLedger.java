package com.jobradar.llmgateway.infra.persistence;

import com.jobradar.llmgateway.application.port.UsageLedger;
import com.jobradar.llmgateway.application.port.UsageRecord;
import com.jobradar.llmgateway.application.port.UsageSummaryRow;
import com.jobradar.llmgateway.domain.Spend;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The usage ledger in Postgres ({@code usage_record}). */
@Repository
public class JdbcUsageLedger implements UsageLedger {

    private final JdbcClient jdbc;

    public JdbcUsageLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(UsageRecord r) {
        jdbc.sql("""
                insert into usage_record (id, user_id, purpose, provider, model, profile, input_tokens, output_tokens,
                                          cost_usd, latency_ms, outcome, cached, created_at)
                values (:id, :userId, :purpose, :provider, :model, :profile, :inputTokens, :outputTokens,
                        :costUsd, :latencyMs, :outcome, :cached, :createdAt)
                """)
                .param("id", r.id())
                .param("userId", r.userId())
                .param("purpose", r.purpose())
                .param("provider", r.provider())
                .param("model", r.model())
                .param("profile", r.profile())
                .param("inputTokens", r.inputTokens())
                .param("outputTokens", r.outputTokens())
                .param("costUsd", r.costUsd())
                .param("latencyMs", (int) Math.min(Integer.MAX_VALUE, r.latencyMs()))
                .param("outcome", r.outcome())
                .param("cached", r.cached())
                .param("createdAt", Timestamp.from(r.createdAt()))
                .update();
    }

    @Override
    public Spend spendSince(Instant start, UUID userId) {
        // One scan of today's rows answers both the global and the per-user question.
        return jdbc.sql("""
                select coalesce(sum(cost_usd), 0) as global_usd,
                       coalesce(sum(cost_usd) filter (where user_id = :userId), 0) as user_usd,
                       count(*) filter (where user_id = :userId and outcome = 'ok' and not cached) as user_calls
                  from usage_record
                 where created_at >= :start
                """)
                .param("userId", userId)
                .param("start", Timestamp.from(start))
                .query((rs, n) -> new Spend(rs.getBigDecimal("global_usd"), rs.getBigDecimal("user_usd"),
                        rs.getLong("user_calls")))
                .single();
    }

    @Override
    public List<UsageSummaryRow> summary(UUID userId, Instant since, ZoneId zone) {
        return jdbc.sql("""
                select (created_at at time zone :zone)::date as day, provider, purpose,
                       count(*) as calls, sum(input_tokens) as input_tokens, sum(output_tokens) as output_tokens,
                       sum(cost_usd) as cost_usd
                  from usage_record
                 where user_id = :userId and created_at >= :since and outcome = 'ok'
                 group by 1, 2, 3
                 order by 1 desc, 2, 3
                """)
                .param("zone", zone.getId())
                .param("userId", userId)
                .param("since", Timestamp.from(since))
                .query((rs, n) -> new UsageSummaryRow(rs.getDate("day").toLocalDate(), rs.getString("provider"),
                        rs.getString("purpose"), rs.getLong("calls"), rs.getLong("input_tokens"),
                        rs.getLong("output_tokens"), zeroIfNull(rs.getBigDecimal("cost_usd"))))
                .list();
    }

    @Override
    public int deleteUser(UUID userId) {
        return jdbc.sql("delete from usage_record where user_id = :userId").param("userId", userId).update();
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
