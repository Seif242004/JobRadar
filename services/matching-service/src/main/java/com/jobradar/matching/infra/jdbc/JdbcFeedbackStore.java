package com.jobradar.matching.infra.jdbc;

import static com.jobradar.matching.infra.jdbc.Sql.ts;

import com.jobradar.matching.application.port.FeedbackStore;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcFeedbackStore implements FeedbackStore {

    private final JdbcClient jdbc;
    private final JsonColumns json;

    JdbcFeedbackStore(JdbcClient jdbc, JsonColumns json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void save(Entry e) {
        jdbc.sql("""
                insert into feedback (id, user_id, posting_id, kind, fit_score, features, created_at)
                values (:id, :user, :posting, :kind, :fit, cast(:features as jsonb), :at)
                """)
                .param("id", e.id())
                .param("user", e.userId())
                .param("posting", e.postingId())
                .param("kind", e.kind().name())
                .param("fit", e.fitScore())
                .param("features", json.write(e.features()))
                .param("at", ts(e.createdAt()))
                .update();
    }

    @Override
    public void deleteUser(UUID userId) {
        jdbc.sql("delete from feedback where user_id = :user").param("user", userId).update();
    }
}
