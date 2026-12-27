package com.jobradar.matching.infra.jdbc;

import static com.jobradar.matching.infra.jdbc.Sql.instant;
import static com.jobradar.matching.infra.jdbc.Sql.nullableDouble;
import static com.jobradar.matching.infra.jdbc.Sql.textArray;
import static com.jobradar.matching.infra.jdbc.Sql.textList;
import static com.jobradar.matching.infra.jdbc.Sql.ts;
import static com.jobradar.matching.infra.jdbc.Sql.uuidArray;

import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.domain.PostingBrief;
import com.jobradar.matching.domain.PostingFacets;
import com.jobradar.matching.domain.PostingSnapshot;
import java.lang.ref.SoftReference;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPostingStore implements PostingStore {

    static final String COLUMNS = """
            p.posting_id, p.title, p.company_name, p.location, p.remote_policy, p.level, p.job_type, p.description,
            p.description_length, p.source, p.trust_score, p.low_trust, p.trust_flags, p.deadline, p.posted_at, p.first_seen_at, p.closed_at,
            p.kind, p.seniority, p.field, p.for_students, p.salary_text, p.country, p.facets_version""";

    /** The columns for lists and details: the description only where the brief is not stored yet. */
    static final String LIST_COLUMNS = COLUMNS.replace("p.description,",
            "case when p.facets_version >= " + PostingFacets.TEXT_VERSION + " then null else p.description end as description,")
            + ", p.brief";

    /** The columns the first pass of the filters reads. */
    private static final String OUTLINE_COLUMNS = COLUMNS.replace("p.description,", "null::text as description,");

    /**
     * Every open posting's outline, kept while no posting changes: each profile edit goes through all of
     * them, which was nearly a megabyte read from the database every time. Softly held, so the memory is
     * given back when the heap runs short.
     */
    private record Outlines(String stamp, List<PostingSnapshot> open) {}

    private volatile SoftReference<Outlines> outlines = new SoftReference<>(null);

    private final JdbcClient jdbc;

    JdbcPostingStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<PostingSnapshot> find(UUID postingId) {
        return jdbc.sql("select " + COLUMNS + " from posting_embedding p where p.posting_id = :id")
                .param("id", postingId)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public Optional<String> contentHash(UUID postingId) {
        return jdbc.sql("select content_hash from posting_embedding where posting_id = :id")
                .param("id", postingId)
                .query(String.class)
                .optional();
    }

    @Override
    public void upsert(PostingSnapshot p, String contentHash, Instant now) {
        PostingFacets facets = PostingFacets.of(p);
        // A changed text invalidates the vector (and its model and time) in the same statement.
        jdbc.sql("""
                insert into posting_embedding (posting_id, content_hash, title, company_name, location, remote_policy,
                    level, job_type, description, description_length, source, trust_score, low_trust, trust_flags,
                    deadline, posted_at, first_seen_at, closed_at, updated_at, kind, seniority, field, for_students,
                    salary_text, country, facets_version, brief)
                values (:id, :hash, :title, :company, :location, :remote, :level, :jobType, :description, :length,
                    :source, :trust, :lowTrust, cast(:trustFlags as text[]), :deadline, :postedAt, :firstSeenAt, :closedAt, :now,
                    :kind, :seniority, :field, :forStudents, :salary, :country, :facetsVersion, :brief)
                on conflict (posting_id) do update set
                    embedding = case when posting_embedding.content_hash = excluded.content_hash
                                     then posting_embedding.embedding end,
                    embedding_model = case when posting_embedding.content_hash = excluded.content_hash
                                           then posting_embedding.embedding_model end,
                    embedded_at = case when posting_embedding.content_hash = excluded.content_hash
                                       then posting_embedding.embedded_at end,
                    content_hash = excluded.content_hash, title = excluded.title,
                    company_name = excluded.company_name, location = excluded.location,
                    remote_policy = excluded.remote_policy, level = excluded.level, job_type = excluded.job_type,
                    description = excluded.description, description_length = excluded.description_length,
                    source = excluded.source, trust_score = excluded.trust_score, low_trust = excluded.low_trust,
                    trust_flags = excluded.trust_flags, deadline = excluded.deadline,
                    posted_at = excluded.posted_at, first_seen_at = excluded.first_seen_at,
                    closed_at = excluded.closed_at, updated_at = excluded.updated_at,
                    kind = excluded.kind, seniority = excluded.seniority, field = excluded.field,
                    for_students = excluded.for_students, salary_text = excluded.salary_text,
                    country = excluded.country, facets_version = excluded.facets_version, brief = excluded.brief
                """)
                .param("id", p.id())
                .param("hash", contentHash)
                .param("title", p.title() == null ? "" : p.title())
                .param("company", p.companyName())
                .param("location", p.location())
                .param("remote", p.remotePolicy())
                .param("level", p.level())
                .param("jobType", p.jobType())
                .param("description", p.description())
                .param("length", p.descriptionLength())
                .param("source", p.source())
                .param("trust", p.trustScore())
                .param("lowTrust", p.lowTrust())
                .param("trustFlags", textArray(p.trustFlags()))
                .param("deadline", ts(p.deadline()))
                .param("postedAt", ts(p.postedAt()))
                .param("firstSeenAt", ts(p.firstSeenAt() == null ? now : p.firstSeenAt()))
                .param("closedAt", ts(p.closedAt()))
                .param("now", ts(now))
                .param("kind", facets.kind())
                .param("seniority", facets.seniority())
                .param("field", facets.field())
                .param("forStudents", facets.forStudents())
                .param("salary", facets.salary())
                .param("country", facets.country())
                .param("facetsVersion", PostingFacets.VERSION)
                .param("brief", PostingBrief.of(p.description()))
                .update();
    }

    @Override
    public Optional<String> embeddingModel(UUID postingId) {
        return jdbc.sql("""
                select coalesce(embedding_model, 'unknown') from posting_embedding
                where posting_id = :id and embedding is not null
                """)
                .param("id", postingId)
                .query(String.class)
                .optional();
    }

    @Override
    public void saveEmbedding(UUID postingId, float[] vector, String model, Instant now) {
        jdbc.sql("""
                update posting_embedding set embedding = cast(:vector as halfvec), embedding_model = :model, embedded_at = :now
                where posting_id = :id
                """)
                .param("vector", PgVector.literal(vector))
                .param("model", model)
                .param("now", ts(now))
                .param("id", postingId)
                .update();
    }

    @Override
    public boolean markClosed(UUID postingId, Instant closedAt) {
        return jdbc.sql("update posting_embedding set closed_at = coalesce(closed_at, :at), updated_at = :at where posting_id = :id")
                .param("at", ts(closedAt))
                .param("id", postingId)
                .update() == 1;
    }

    @Override
    public List<PostingSnapshot> outlinesOpenSince(Instant since) {
        // Same date the age filter uses: the posting's own date when the source gives one.
        return openOutlines().stream()
                .filter(p -> !(p.postedAt() != null ? p.postedAt() : p.firstSeenAt()).isBefore(since))
                .toList();
    }

    private List<PostingSnapshot> openOutlines() {
        String stamp = jdbc.sql("select count(*) || ' ' || coalesce(max(updated_at)::text, '') from posting_embedding"
                        + " where closed_at is null")
                .query(String.class)
                .single();
        Outlines known = outlines.get();
        if (known == null || !known.stamp().equals(stamp)) {
            known = new Outlines(stamp, jdbc.sql("select " + OUTLINE_COLUMNS
                            + " from posting_embedding p where p.closed_at is null order by p.first_seen_at desc")
                    .query((rs, n) -> map(rs))
                    .list());
            outlines = new SoftReference<>(known);
        }
        return known.open();
    }

    @Override
    public List<PostingSnapshot> findAll(Collection<UUID> postingIds) {
        if (postingIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select " + COLUMNS + " from posting_embedding p where p.posting_id = any(cast(:ids as uuid[]))")
                .param("ids", uuidArray(postingIds))
                .query((rs, n) -> map(rs))
                .list();
    }

    @Override
    public Map<UUID, String> embeddingModels(Collection<UUID> postingIds) {
        Map<UUID, String> models = new HashMap<>();
        if (postingIds.isEmpty()) {
            return models;
        }
        jdbc.sql("""
                select posting_id, coalesce(embedding_model, 'unknown') as model from posting_embedding
                where posting_id = any(cast(:ids as uuid[])) and embedding is not null
                """)
                .param("ids", uuidArray(postingIds))
                .query(rs -> {
                    models.put(rs.getObject("posting_id", UUID.class), rs.getString("model"));
                });
        return models;
    }

    @Override
    public List<PostingSnapshot> staleOpen(String model, int limit) {
        return jdbc.sql("""
                select %s from posting_embedding p
                where p.closed_at is null and (p.embedding is null or p.embedding_model is distinct from :model)
                order by coalesce(p.posted_at, p.first_seen_at) desc
                limit :limit
                """.formatted(COLUMNS))
                .param("model", model)
                .param("limit", limit)
                .query((rs, n) -> map(rs))
                .list();
    }

    @Override
    public List<SimilarPosting> nearestOpen(float[] query, String model, int limit) {
        // <=> is cosine distance, compared with every open posting: a few thousand take milliseconds.
        return jdbc.sql("""
                select posting_id, title, company_name, 1 - (embedding <=> cast(:q as halfvec)) as similarity
                from posting_embedding
                where closed_at is null and embedding is not null and embedding_model = :model
                order by embedding <=> cast(:q as halfvec)
                limit :limit
                """)
                .param("q", PgVector.literal(query))
                .param("model", model)
                .param("limit", limit)
                .query((rs, n) -> new SimilarPosting(rs.getObject("posting_id", UUID.class), rs.getString("title"),
                        rs.getString("company_name"), rs.getDouble("similarity")))
                .list();
    }

    static PostingSnapshot map(ResultSet rs) throws SQLException {
        return new PostingSnapshot(
                rs.getObject("posting_id", UUID.class),
                rs.getString("title"),
                rs.getString("company_name"),
                rs.getString("location"),
                rs.getString("remote_policy"),
                rs.getString("level"),
                rs.getString("job_type"),
                rs.getString("description"),
                rs.getInt("description_length"),
                rs.getString("source"),
                nullableDouble(rs, "trust_score"),
                rs.getBoolean("low_trust"),
                textList(rs, "trust_flags"),
                instant(rs, "deadline"),
                instant(rs, "posted_at"),
                instant(rs, "first_seen_at"),
                instant(rs, "closed_at"));
    }

    /** The stored facets, or freshly read ones for a row the backfill has not reached yet. */
    static PostingFacets facets(ResultSet rs, PostingSnapshot posting) throws SQLException {
        int version = rs.getInt("facets_version");
        if (rs.wasNull() || version < PostingFacets.TEXT_VERSION) {
            return PostingFacets.of(posting);
        }
        String field = version < PostingFacets.VERSION ? PostingFacets.fieldOf(posting.title()) : rs.getString("field");
        return new PostingFacets(rs.getString("kind"), rs.getString("seniority"), field,
                rs.getBoolean("for_students"), rs.getString("salary_text"), rs.getString("country"));
    }

    /** The stored brief, or a freshly read one for a row the backfill has not reached yet. */
    static String brief(ResultSet rs, PostingSnapshot posting) throws SQLException {
        String stored = rs.getString("brief");
        return stored != null ? stored : PostingBrief.of(posting.description());
    }

    /** Rows whose text was already read need only their title: the text of 6,000 postings is 25 MB. */
    private int backfillFields(int batch) {
        List<Map.Entry<UUID, String>> todo = jdbc.sql("""
                select posting_id, title from posting_embedding
                where facets_version >= :text and facets_version < :version order by posting_id limit :limit
                """)
                .param("text", PostingFacets.TEXT_VERSION)
                .param("version", PostingFacets.VERSION)
                .param("limit", batch)
                .query((rs, n) -> Map.entry(rs.getObject("posting_id", UUID.class), rs.getString("title")))
                .list();
        if (!todo.isEmpty()) {
            jdbc.sql("""
                    update posting_embedding p set field = v.field, facets_version = :version
                    from unnest(cast(:ids as uuid[]), cast(:fields as text[])) as v (id, field)
                    where p.posting_id = v.id
                    """)
                    .param("version", PostingFacets.VERSION)
                    .param("ids", todo.stream().map(e -> e.getKey().toString()).toArray(String[]::new))
                    .param("fields", todo.stream().map(e -> PostingFacets.fieldOf(e.getValue())).toArray(String[]::new))
                    .update();
        }
        return todo.size();
    }

    @Override
    public int backfillFacets(int batch) {
        int fields = backfillFields(batch);
        if (fields > 0) {
            return fields;
        }
        List<PostingSnapshot> todo = jdbc.sql("select " + COLUMNS + """
                 from posting_embedding p
                where p.facets_version is null or p.facets_version < :version
                order by p.posting_id limit :limit
                """)
                .param("version", PostingFacets.TEXT_VERSION)
                .param("limit", batch)
                .query((rs, n) -> map(rs))
                .list();
        for (PostingSnapshot p : todo) {
            PostingFacets f = PostingFacets.of(p);
            jdbc.sql("""
                    update posting_embedding set kind = :kind, seniority = :seniority, field = :field,
                        for_students = :forStudents, salary_text = :salary, country = :country, facets_version = :version,
                        brief = :brief
                    where posting_id = :id
                    """)
                    .param("kind", f.kind())
                    .param("seniority", f.seniority())
                    .param("field", f.field())
                    .param("forStudents", f.forStudents())
                    .param("salary", f.salary())
                    .param("country", f.country())
                    .param("version", PostingFacets.VERSION)
                    .param("brief", PostingBrief.of(p.description()))
                    .param("id", p.id())
                    .update();
        }
        return todo.size();
    }
}
