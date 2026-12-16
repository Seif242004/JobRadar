package com.jobradar.llmgateway.infra.persistence;

import com.jobradar.llmgateway.application.port.BudgetStore;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Budget overrides in Postgres ({@code budget}). */
@Repository
public class JdbcBudgetStore implements BudgetStore {

    private final JdbcClient jdbc;

    public JdbcBudgetStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Limit> find(Scope scope, String subject) {
        return jdbc.sql("select daily_usd, daily_calls from budget where scope = :scope and subject = :subject")
                .param("scope", scope.name())
                .param("subject", subject)
                .query((rs, n) -> new Limit(rs.getBigDecimal("daily_usd"), (Integer) rs.getObject("daily_calls")))
                .optional();
    }

    @Override
    public int deleteUser(String userId) {
        return jdbc.sql("delete from budget where scope = 'USER' and subject = :subject")
                .param("subject", userId)
                .update();
    }
}
