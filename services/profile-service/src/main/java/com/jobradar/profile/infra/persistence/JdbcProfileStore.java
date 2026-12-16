package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.ProfileStore;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Provisioning with {@code insert ... on conflict do nothing}: two concurrent first requests (or the
 * registration event racing the user's first call) both succeed and create exactly one profile. Runs
 * on the same connection as JPA inside the caller's transaction, so the rows are visible to the
 * entity queries that follow.
 */
@Component
class JdbcProfileStore implements ProfileStore {

    private final JdbcClient jdbc;

    JdbcProfileStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean provision(UUID userId, Instant now) {
        Timestamp ts = Timestamp.from(now);
        int created = jdbc.sql("""
                insert into profile (user_id, created_at, updated_at) values (:id, :now, :now)
                on conflict (user_id) do nothing
                """).param("id", userId).param("now", ts).update();
        // Defaults for every preference column live in the migration, the single source of truth.
        jdbc.sql("insert into preferences (user_id, updated_at) values (:id, :now) on conflict (user_id) do nothing")
                .param("id", userId).param("now", ts).update();
        jdbc.sql("insert into cv_header (user_id, updated_at) values (:id, :now) on conflict (user_id) do nothing")
                .param("id", userId).param("now", ts).update();
        return created == 1;
    }

    @Override
    public boolean erase(UUID userId) {
        // Every user table references profile with on delete cascade.
        return jdbc.sql("delete from profile where user_id = :id").param("id", userId).update() == 1;
    }
}
