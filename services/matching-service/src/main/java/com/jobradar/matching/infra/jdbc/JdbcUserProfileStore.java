package com.jobradar.matching.infra.jdbc;

import static com.jobradar.matching.infra.jdbc.Sql.ts;

import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.MatchingPreferences;
import com.jobradar.matching.domain.Track;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;

@Repository
class JdbcUserProfileStore implements UserProfileStore {

    private static final TypeReference<List<Track>> TRACKS = new TypeReference<>() {};
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonColumns json;

    JdbcUserProfileStore(JdbcClient jdbc, JsonColumns json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void upsert(UserMatchingProfile profile, Instant now) {
        jdbc.sql("""
                insert into user_matching_profile (user_id, preferences, tracks, watchlist, updated_at)
                values (:user, cast(:preferences as jsonb), cast(:tracks as jsonb), cast(:watchlist as jsonb), :now)
                on conflict (user_id) do update set preferences = excluded.preferences, tracks = excluded.tracks,
                    watchlist = excluded.watchlist, updated_at = excluded.updated_at
                """)
                .param("user", profile.userId())
                .param("preferences", json.write(profile.preferences()))
                .param("tracks", json.write(profile.tracks()))
                .param("watchlist", json.write(profile.watchlist()))
                .param("now", ts(now))
                .update();
    }

    @Override
    public Optional<UserMatchingProfile> find(UUID userId) {
        return jdbc.sql("select user_id, preferences, tracks, watchlist from user_matching_profile where user_id = :user")
                .param("user", userId)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public List<UserMatchingProfile> findAll() {
        return jdbc.sql("select user_id, preferences, tracks, watchlist from user_matching_profile order by user_id")
                .query((rs, n) -> map(rs))
                .list();
    }

    @Override
    public void delete(UUID userId) {
        jdbc.sql("delete from user_matching_profile where user_id = :user").param("user", userId).update();
    }

    private UserMatchingProfile map(ResultSet rs) throws SQLException {
        return new UserMatchingProfile(
                rs.getObject("user_id", UUID.class),
                json.read(rs.getString("preferences"), MatchingPreferences.class),
                json.read(rs.getString("tracks"), TRACKS),
                json.read(rs.getString("watchlist"), STRINGS));
    }
}
