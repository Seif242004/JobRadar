package com.jobradar.ingestion.infra.jdbc;

import static com.jobradar.ingestion.infra.jdbc.Sql.ts;

import com.jobradar.contracts.UuidV7;
import com.jobradar.ingestion.application.port.CompanyStore;
import com.jobradar.ingestion.domain.AtsBoard;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCompanyStore implements CompanyStore {

    private final JdbcClient jdbc;
    private final Clock clock;

    JdbcCompanyStore(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public UUID upsert(String name, String normalizedName, AtsBoard ats) {
        // "do update" (not "do nothing") so "returning" also yields the existing row's ID.
        return jdbc.sql("""
                insert into company (id, name, normalized_name, ats_type, ats_board_token, created_at)
                values (:id, :name, :normalizedName, :atsType, :boardToken, :now)
                on conflict (normalized_name) do update set
                    ats_board_token = case when company.ats_type is null then excluded.ats_board_token
                                           else company.ats_board_token end,
                    ats_type = coalesce(company.ats_type, excluded.ats_type)
                returning id
                """)
                .param("id", UuidV7.next(clock))
                .param("name", name)
                .param("normalizedName", normalizedName)
                .param("atsType", ats == null ? null : ats.atsType())
                .param("boardToken", ats == null ? null : ats.boardToken())
                .param("now", ts(clock.instant()))
                .query(UUID.class)
                .single();
    }
}
