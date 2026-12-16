package com.jobradar.tailoring.infra.jdbc;

import com.jobradar.tailoring.application.BaseCvScore;
import com.jobradar.tailoring.application.port.AtsReportStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAtsReportStore implements AtsReportStore {

    private final JdbcClient jdbc;

    JdbcAtsReportStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void replace(UUID userId, UUID postingId, List<BaseCvScore> scores, Instant at) {
        // Delete then insert: a base CV the user removed must not keep a stale row.
        jdbc.sql("delete from ats_report where user_id = :user and posting_id = :posting")
                .param("user", userId)
                .param("posting", postingId)
                .update();
        for (BaseCvScore score : scores) {
            jdbc.sql("""
                    insert into ats_report (user_id, posting_id, base_cv_id, name, score, matched, missing, created_at)
                    values (:user, :posting, :baseCv, :name, :score, cast(:matched as text[]), cast(:missing as text[]), :at)
                    on conflict (user_id, posting_id, base_cv_id) do update
                       set name = excluded.name, score = excluded.score, matched = excluded.matched,
                           missing = excluded.missing, created_at = excluded.created_at
                    """)
                    .param("user", userId)
                    .param("posting", postingId)
                    .param("baseCv", score.baseCvId())
                    .param("name", score.name())
                    .param("score", score.score())
                    .param("matched", Sql.textArray(score.matchedKeywords()))
                    .param("missing", Sql.textArray(score.missingKeywords()))
                    .param("at", Sql.ts(at))
                    .update();
        }
    }

    @Override
    public List<BaseCvScore> find(UUID userId, UUID postingId, Instant since) {
        return jdbc.sql("""
                select base_cv_id, name, score, matched, missing from ats_report
                 where user_id = :user and posting_id = :posting and created_at >= :since
                """)
                .param("user", userId)
                .param("posting", postingId)
                .param("since", Sql.ts(since))
                .query((rs, row) -> new BaseCvScore(rs.getObject("base_cv_id", UUID.class), rs.getString("name"),
                        Sql.score(rs, "score"), Sql.strings(rs, "matched"), Sql.strings(rs, "missing")))
                .list();
    }

    @Override
    public int deleteByUser(UUID userId) {
        return jdbc.sql("delete from ats_report where user_id = :user").param("user", userId).update();
    }
}
