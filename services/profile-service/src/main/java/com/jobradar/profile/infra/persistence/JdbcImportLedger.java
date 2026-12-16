package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.ImportLedger;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The primary key (user, hash) makes "already imported?" and "remember it" one atomic statement. */
@Component
class JdbcImportLedger implements ImportLedger {

    private final JdbcClient jdbc;

    JdbcImportLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean recordIfNew(UUID userId, String kind, String contentHash, Instant now) {
        return jdbc.sql("""
                insert into profile_import (user_id, content_hash, kind, imported_at)
                values (:userId, :hash, :kind, :now)
                on conflict (user_id, content_hash) do nothing
                """)
                .param("userId", userId)
                .param("hash", contentHash)
                .param("kind", kind)
                .param("now", Timestamp.from(now))
                .update() == 1;
    }
}
