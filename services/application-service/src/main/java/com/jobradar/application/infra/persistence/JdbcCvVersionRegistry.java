package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.CvVersionRegistry;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCvVersionRegistry implements CvVersionRegistry {

    private final JdbcClient jdbc;

    JdbcCvVersionRegistry(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(UUID cvVersionId, UUID userId, UUID postingId, double atsScore, Instant now) {
        jdbc.sql("""
                insert into cv_version_ref (cv_version_id, user_id, posting_id, ats_score, created_at)
                values (:id, :userId, :postingId, :ats, :now)
                on conflict (cv_version_id) do nothing
                """)
                .param("id", cvVersionId).param("userId", userId).param("postingId", postingId)
                .param("ats", atsScore).param("now", Timestamp.from(now))
                .update();
    }

    @Override
    public boolean belongsTo(UUID cvVersionId, UUID userId) {
        return jdbc.sql("select count(*) from cv_version_ref where cv_version_id = :id and user_id = :userId")
                .param("id", cvVersionId).param("userId", userId)
                .query(Long.class).single() > 0;
    }

    @Override
    public Optional<UUID> latestFor(UUID userId, UUID postingId) {
        return jdbc.sql("""
                select cv_version_id from cv_version_ref where user_id = :userId and posting_id = :postingId
                order by created_at desc limit 1
                """)
                .param("userId", userId).param("postingId", postingId)
                .query(UUID.class).optional();
    }

    @Override
    public void deleteByUserId(UUID userId) {
        jdbc.sql("delete from cv_version_ref where user_id = :userId").param("userId", userId).update();
    }
}
