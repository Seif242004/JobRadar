package com.jobradar.matching.infra.jdbc;

import static com.jobradar.matching.infra.jdbc.Sql.ts;
import static com.jobradar.matching.infra.jdbc.Sql.uuidArray;

import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.domain.NearBullet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcBulletStore implements BulletStore {

    private final JdbcClient jdbc;

    JdbcBulletStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, String> hashes(UUID userId) {
        Map<UUID, String> hashes = new HashMap<>();
        jdbc.sql("select bullet_id, text_hash from bullet_embedding where user_id = :user")
                .param("user", userId)
                .query(rs -> {
                    hashes.put(rs.getObject("bullet_id", UUID.class), rs.getString("text_hash"));
                });
        return hashes;
    }

    @Override
    public void upsert(UUID userId, UUID bulletId, String text, String textHash, Instant now) {
        jdbc.sql("""
                insert into bullet_embedding (bullet_id, user_id, text, text_hash, updated_at)
                values (:id, :user, :text, :hash, :now)
                on conflict (bullet_id) do update set
                    embedding = case when bullet_embedding.text_hash = excluded.text_hash then bullet_embedding.embedding end,
                    embedding_model = case when bullet_embedding.text_hash = excluded.text_hash
                                           then bullet_embedding.embedding_model end,
                    updated_at = case when bullet_embedding.text_hash = excluded.text_hash
                                      then bullet_embedding.updated_at else excluded.updated_at end,
                    user_id = excluded.user_id, text = excluded.text, text_hash = excluded.text_hash
                """)
                .param("id", bulletId)
                .param("user", userId)
                .param("text", text)
                .param("hash", textHash)
                .param("now", ts(now))
                .update();
    }

    @Override
    public void deleteOthers(UUID userId, Collection<UUID> keep) {
        jdbc.sql("delete from bullet_embedding where user_id = :user and not (bullet_id = any (cast(:keep as uuid[])))")
                .param("user", userId)
                .param("keep", uuidArray(keep))
                .update();
    }

    @Override
    public List<PendingBullet> pending(UUID userId, String model) {
        return jdbc.sql("""
                select bullet_id, text from bullet_embedding
                where user_id = :user
                  and (embedding is null or (cast(:model as text) is not null and embedding_model is distinct from :model))
                order by bullet_id
                """)
                .param("user", userId)
                .param("model", model)
                .query((rs, n) -> new PendingBullet(rs.getObject("bullet_id", UUID.class), rs.getString("text")))
                .list();
    }

    @Override
    public List<PendingBullet> lines(UUID userId) {
        return jdbc.sql("select bullet_id, text from bullet_embedding where user_id = :user")
                .param("user", userId)
                .query((rs, n) -> new PendingBullet(rs.getObject("bullet_id", UUID.class), rs.getString("text")))
                .list();
    }

    @Override
    public void saveEmbedding(UUID bulletId, float[] vector, String model, Instant now) {
        jdbc.sql("""
                update bullet_embedding set embedding = cast(:vector as halfvec), embedding_model = :model, updated_at = :now
                where bullet_id = :id
                """)
                .param("vector", PgVector.literal(vector))
                .param("model", model)
                .param("now", ts(now))
                .param("id", bulletId)
                .update();
    }

    @Override
    public List<NearBullet> nearest(UUID userId, UUID postingId, int limit) {
        // Cosine distance (<=>) to the posting's vector, joined in so the 1024 floats never leave the database.
        return jdbc.sql("""
                select b.bullet_id, b.text, 1 - (b.embedding <=> p.embedding) as similarity
                from bullet_embedding b
                join posting_embedding p on p.posting_id = :posting
                where b.user_id = :user and b.embedding is not null and p.embedding is not null
                  and b.embedding_model = p.embedding_model
                order by b.embedding <=> p.embedding
                limit :limit
                """)
                .param("posting", postingId)
                .param("user", userId)
                .param("limit", limit)
                .query((rs, n) -> new NearBullet(rs.getObject("bullet_id", UUID.class), rs.getString("text"),
                        rs.getDouble("similarity")))
                .list();
    }

    /** One index range of the user's bullets per pair; the vectors never leave the database. */
    private static final String NEAREST = """
            cross join lateral (
                select b.bullet_id, b.text, 1 - (b.embedding <=> p.embedding) as similarity
                from bullet_embedding b
                where b.user_id = %s and b.embedding is not null and b.embedding_model = p.embedding_model
                order by b.embedding <=> p.embedding
                limit :limit) n
            """;

    @Override
    public Map<UUID, List<NearBullet>> nearestByUser(Collection<UUID> userIds, UUID postingId, int limit) {
        if (userIds.isEmpty()) {
            return new HashMap<>();
        }
        return grouped(jdbc.sql("select u.id as owner, n.bullet_id, n.text, n.similarity"
                        + " from (select embedding, embedding_model from posting_embedding"
                        + " where posting_id = :posting and embedding is not null) p"
                        + " cross join unnest(cast(:users as uuid[])) as u(id) " + NEAREST.formatted("u.id"))
                .param("posting", postingId)
                .param("users", uuidArray(userIds))
                .param("limit", limit));
    }

    @Override
    public Map<UUID, List<NearBullet>> nearestByPosting(UUID userId, Collection<UUID> postingIds, int limit) {
        if (postingIds.isEmpty()) {
            return new HashMap<>();
        }
        return grouped(jdbc.sql("select p.posting_id as owner, n.bullet_id, n.text, n.similarity"
                        + " from (select posting_id, embedding, embedding_model from posting_embedding"
                        + " where posting_id = any(cast(:postings as uuid[])) and embedding is not null) p "
                        + NEAREST.formatted(":user"))
                .param("user", userId)
                .param("postings", uuidArray(postingIds))
                .param("limit", limit));
    }

    /** Nearest first per owner: the lateral query returns each owner's rows in that order. */
    private static Map<UUID, List<NearBullet>> grouped(JdbcClient.StatementSpec sql) {
        Map<UUID, List<NearBullet>> nearest = new HashMap<>();
        sql.query(rs -> {
            nearest.computeIfAbsent(rs.getObject("owner", UUID.class), k -> new ArrayList<>())
                    .add(new NearBullet(rs.getObject("bullet_id", UUID.class), rs.getString("text"),
                            rs.getDouble("similarity")));
        });
        nearest.values().forEach(l -> l.sort(Comparator.comparingDouble(NearBullet::similarity).reversed()));
        return nearest;
    }

    @Override
    public List<UUID> usersWithPending(String model) {
        return jdbc.sql("""
                select distinct b.user_id from bullet_embedding b
                join user_matching_profile u on u.user_id = b.user_id and (u.preferences ->> 'aiConsent')::boolean
                where b.embedding is null
                   or (cast(:model as text) is not null and b.embedding_model is distinct from :model)
                """)
                .param("model", model)
                .query(UUID.class)
                .list();
    }

    @Override
    public Map<UUID, String> texts(UUID userId, Collection<UUID> bulletIds) {
        Map<UUID, String> texts = new HashMap<>();
        if (bulletIds.isEmpty()) {
            return texts;
        }
        jdbc.sql("select bullet_id, text from bullet_embedding where user_id = :user and bullet_id = any (cast(:ids as uuid[]))")
                .param("user", userId)
                .param("ids", uuidArray(bulletIds))
                .query(rs -> {
                    texts.put(rs.getObject("bullet_id", UUID.class), rs.getString("text"));
                });
        return texts;
    }

    @Override
    public void deleteUser(UUID userId) {
        jdbc.sql("delete from bullet_embedding where user_id = :user").param("user", userId).update();
    }
}
