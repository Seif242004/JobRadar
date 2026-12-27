package com.jobradar.identity.infra.persistence;

import com.jobradar.identity.application.People;
import com.jobradar.identity.application.port.PeopleReader;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Plain SQL: these reads join and count, and load no account into memory. */
@Repository
class JdbcPeopleReader implements PeopleReader {

    private final JdbcClient jdbc;

    JdbcPeopleReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<People.Person> find(String query, int limit) {
        return jdbc.sql("""
                select u.id, u.email, u.display_name, u.created_at,
                       exists (select 1 from app_user_role r where r.user_id = u.id and r.role = 'ADMIN') as admin,
                       greatest(u.last_login_at, (select max(t.issued_at) from refresh_token t where t.user_id = u.id)) as seen
                from app_user u
                where u.deleted_at is null
                  and (:query = '' or strpos(lower(u.display_name), lower(:query)) > 0 or strpos(u.email, lower(:query)) > 0)
                order by u.created_at desc, u.id desc
                limit :limit
                """)
                .param("query", query)
                .param("limit", limit)
                .query((rs, n) -> new People.Person(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("display_name"), rs.getBoolean("admin"), instant(rs, "created_at"), instant(rs, "seen")))
                .list();
    }

    @Override
    public People.Counts count(Instant weekAgo, Instant now) {
        return jdbc.sql("""
                select count(*) as people,
                       count(*) filter (where u.created_at >= :weekAgo) as joined,
                       count(*) filter (where u.last_login_at >= :weekAgo or exists (
                           select 1 from refresh_token t where t.user_id = u.id and t.issued_at >= :weekAgo)) as seen,
                       (select count(*) from invite i where i.used_at is null and i.expires_at > :now) as invites
                from app_user u where u.deleted_at is null
                """)
                .param("weekAgo", OffsetDateTime.ofInstant(weekAgo, ZoneOffset.UTC))
                .param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .query((rs, n) -> new People.Counts(rs.getLong("people"), rs.getLong("seen"), rs.getLong("joined"),
                        rs.getLong("invites")))
                .single();
    }

    @Override
    public long databaseBytes() {
        return jdbc.sql("select pg_database_size(current_database())").query(Long.class).single();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
