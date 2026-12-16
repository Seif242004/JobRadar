package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.UserLocks;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * A transaction-scoped advisory lock per user: concurrent approvals of the same user queue up behind it
 * until the first commits, so "count today's approvals, then approve" is atomic. Other users never wait.
 */
@Repository
class PostgresUserLocks implements UserLocks {

    // Namespaces the lock key so it cannot collide with another feature's advisory locks.
    private static final int APPROVALS = 0x41505052;   // "APPR"

    private final JdbcClient jdbc;

    PostgresUserLocks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lockApprovals(UUID userId) {
        jdbc.sql("select pg_advisory_xact_lock(:ns, hashtext(:user))")
                .param("ns", APPROVALS).param("user", userId.toString())
                .query((rs, n) -> 1).list();
    }
}
