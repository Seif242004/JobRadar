package com.jobradar.matching.infra.jdbc;

import static com.jobradar.matching.infra.jdbc.Sql.instant;
import static com.jobradar.matching.infra.jdbc.Sql.nullableDouble;
import static com.jobradar.matching.infra.jdbc.Sql.nullableUuid;
import static com.jobradar.matching.infra.jdbc.Sql.ts;
import static com.jobradar.matching.infra.jdbc.Sql.uuidArray;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.matching.application.MatchExplanation;
import com.jobradar.matching.application.MatchRecord;
import com.jobradar.matching.application.port.MatchFilters;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.domain.BandWindow;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.matching.domain.PostingSnapshot;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Band filters are written as comparisons of the posting's reference time against the instants of a
 * {@link BandWindow}, so the rule's numbers stay in {@code Bands} and only the shape lives in SQL.
 */
@Repository
class JdbcMatchStore implements MatchStore {

    /** The instant age counts from; least() skips a null posted_at, exactly like {@code Bands.reference}. */
    private static final String REFERENCE = "least(p.posted_at, p.first_seen_at)";
    private static final String HOT = "(p.deadline is null and " + REFERENCE + " > :hotSince"
            + " and (m.fit_score is null or m.fit_score >= :hotMinFit))";
    private static final String WARM = "(p.deadline is null and " + REFERENCE + " > :warmSince and not " + HOT + ")";
    private static final String BACKLOG = "(p.deadline is null and " + REFERENCE + " <= :warmSince)";
    private static final String DEADLINE = "(p.deadline is not null)";

    /** Fit levels compare the stored fit score with {@link FitLevel}'s thresholds, passed as parameters. */
    private static final String TOP = "(m.fit_score >= :topMinFit)";
    private static final String GOOD = "(m.fit_score >= :goodMinFit and m.fit_score < :topMinFit)";
    private static final String POSSIBLE = "(m.fit_score is null or m.fit_score < :goodMinFit)";

    /** What every list and count shows: eligible matches of open postings the user did not hide. */
    private static final String VISIBLE = """
            m.user_id = :user and m.eligible and p.closed_at is null
            and (m.last_feedback is null or m.last_feedback <> 'HIDDEN')""";

    private static final String SELECT = """
            select m.user_id, m.posting_id, m.eligible, m.ineligible_reason, m.embedding_fit, m.ranker_score, m.llm_fit,
                   m.llm_reason, m.fit_score, m.features, m.explanation, m.track_id, m.best_bullet_ids::text[] as bullet_ids,
                   m.rank_key, m.scored_band, m.scored_at, m.model_version, m.last_feedback, %s
            from match m join posting_embedding p on p.posting_id = m.posting_id
            """.formatted(JdbcPostingStore.COLUMNS);

    private final JdbcClient jdbc;
    private final JsonColumns json;

    JdbcMatchStore(JdbcClient jdbc, JsonColumns json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void upsert(MatchRecord m) {
        // last_feedback is the user's, not the scorer's: a re-score keeps it.
        jdbc.sql("""
                insert into match (user_id, posting_id, eligible, ineligible_reason, embedding_fit, ranker_score, llm_fit,
                    llm_reason, fit_score, features, explanation, track_id, best_bullet_ids, rank_key, scored_band,
                    scored_at, model_version)
                values (:user, :posting, :eligible, :ineligibleReason, :embeddingFit, :rankerScore, :llmFit, :llmReason,
                    :fitScore, cast(:features as jsonb), cast(:explanation as jsonb), :trackId, cast(:bulletIds as uuid[]),
                    :rankKey, :scoredBand, :scoredAt, :modelVersion)
                on conflict (user_id, posting_id) do update set
                    eligible = excluded.eligible, ineligible_reason = excluded.ineligible_reason,
                    embedding_fit = excluded.embedding_fit, ranker_score = excluded.ranker_score,
                    llm_fit = excluded.llm_fit, llm_reason = excluded.llm_reason, fit_score = excluded.fit_score,
                    features = excluded.features, explanation = excluded.explanation, track_id = excluded.track_id,
                    best_bullet_ids = excluded.best_bullet_ids, rank_key = excluded.rank_key,
                    scored_band = excluded.scored_band, scored_at = excluded.scored_at,
                    model_version = excluded.model_version
                """)
                .param("user", m.userId())
                .param("posting", m.postingId())
                .param("eligible", m.eligible())
                .param("ineligibleReason", m.ineligibleReason())
                .param("embeddingFit", m.embeddingFit())
                .param("rankerScore", m.rankerScore())
                .param("llmFit", m.llmFit())
                .param("llmReason", m.llmReason())
                .param("fitScore", m.fitScore())
                .param("features", json.write(m.features()))
                .param("explanation", json.write(m.explanation()))
                .param("trackId", m.trackId())
                .param("bulletIds", uuidArray(m.bestBulletIds()))
                .param("rankKey", m.rankKey())
                .param("scoredBand", m.scoredBand())
                .param("scoredAt", ts(m.scoredAt()))
                .param("modelVersion", m.modelVersion())
                .update();
    }

    @Override
    public Optional<StoredMatch> find(UUID userId, UUID postingId) {
        return jdbc.sql(SELECT + " where m.user_id = :user and m.posting_id = :posting")
                .param("user", userId)
                .param("posting", postingId)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public List<StoredMatch> list(UUID userId, MatchFilters f, BandWindow window, Position after, int limit) {
        StringBuilder sql = new StringBuilder(SELECT).append(" where ").append(VISIBLE);
        Map<String, Object> params = new java.util.HashMap<>(windowParams(window));
        params.put("user", userId);
        if (f.band() != null) {
            sql.append(" and ").append(condition(f.band()));
        }
        if (f.fit() != null) {
            sql.append(" and ").append(condition(f.fit()));
            params.putAll(fitParams());
        }
        if (f.trackId() != null) {
            sql.append(" and m.track_id = :trackId");
            params.put("trackId", f.trackId());
        }
        appendFacetFilters(f, sql, params);
        if (after != null) {
            sql.append(" and (m.rank_key < :rankKey or (m.rank_key = :rankKey and m.posting_id < :postingId))");
            params.put("rankKey", after.rankKey());
            params.put("postingId", after.postingId());
        }
        sql.append(" order by m.rank_key desc, m.posting_id desc limit :limit");
        params.put("limit", limit);
        return jdbc.sql(sql.toString()).params(params).query((rs, n) -> map(rs)).list();
    }

    @Override
    public List<StoredMatch> visible(UUID userId) {
        return jdbc.sql(SELECT + " where " + VISIBLE)
                .param("user", userId)
                .query((rs, n) -> map(rs))
                .list();
    }

    @Override
    public Counts counts(UUID userId, BandWindow window, Instant startOfDay) {
        return jdbc.sql("""
                select count(*) filter (where %s) as hot, count(*) filter (where %s) as warm,
                       count(*) filter (where %s) as backlog, count(*) filter (where %s) as deadline,
                       count(*) filter (where %s) as top, count(*) filter (where %s) as good,
                       count(*) filter (where %s) as possible,
                       count(*) filter (where m.scored_band = 'HOT' and m.scored_at >= :startOfDay) as new_hot_today
                from match m join posting_embedding p on p.posting_id = m.posting_id
                where %s
                """.formatted(HOT, WARM, BACKLOG, DEADLINE, TOP, GOOD, POSSIBLE, VISIBLE))
                .params(windowParams(window))
                .params(fitParams())
                .param("user", userId)
                .param("startOfDay", ts(startOfDay))
                .query((rs, n) -> {
                    Map<Band, Long> perBand = new EnumMap<>(Band.class);
                    perBand.put(Band.HOT, rs.getLong("hot"));
                    perBand.put(Band.WARM, rs.getLong("warm"));
                    perBand.put(Band.BACKLOG, rs.getLong("backlog"));
                    perBand.put(Band.DEADLINE, rs.getLong("deadline"));
                    Map<FitLevel, Long> perFit = new EnumMap<>(FitLevel.class);
                    perFit.put(FitLevel.TOP, rs.getLong("top"));
                    perFit.put(FitLevel.GOOD, rs.getLong("good"));
                    perFit.put(FitLevel.POSSIBLE, rs.getLong("possible"));
                    return new Counts(perBand, perFit, rs.getLong("new_hot_today"));
                })
                .single();
    }

    @Override
    public void setFeedback(UUID userId, UUID postingId, FeedbackKind kind) {
        jdbc.sql("update match set last_feedback = :kind where user_id = :user and posting_id = :posting")
                .param("kind", kind.name())
                .param("user", userId)
                .param("posting", postingId)
                .update();
    }

    @Override
    public void clearFeedback(UUID userId, UUID postingId) {
        jdbc.sql("update match set last_feedback = null where user_id = :user and posting_id = :posting")
                .param("user", userId)
                .param("posting", postingId)
                .update();
    }

    @Override
    public void deleteUser(UUID userId) {
        jdbc.sql("delete from match where user_id = :user").param("user", userId).update();
    }

    /**
     * The facet filters. Values arrive as bind parameters only (never in the SQL text). A row whose
     * facets the backfill has not reached yet is kept rather than hidden, so a fresh deploy shows
     * everything until it catches up.
     */
    static void appendFacetFilters(MatchFilters f, StringBuilder sql, Map<String, Object> params) {
        String pending = "p.facets_version is null or ";
        if (f.text() != null) {
            sql.append(" and (p.title ilike :text or p.company_name ilike :text)");
            params.put("text", "%" + likeEscape(f.text()) + "%");
        }
        if (f.company() != null) {
            sql.append(" and p.company_name ilike :company");
            params.put("company", "%" + likeEscape(f.company()) + "%");
        }
        if (!f.countries().isEmpty()) {
            sql.append(" and (").append(pending).append("p.country = any(cast(:countries as text[]))");
            if (f.includeRemoteAnywhere()) {
                sql.append(" or (p.country is null and p.remote_policy = 'REMOTE')");
            }
            sql.append(")");
            params.put("countries", Sql.textArray(f.countries()));
        }
        if (!f.remote().isEmpty()) {
            sql.append(" and p.remote_policy = any(cast(:remote as text[]))");
            params.put("remote", Sql.textArray(f.remote()));
        }
        if (!f.kinds().isEmpty()) {
            sql.append(" and (").append(pending).append("p.kind = any(cast(:kinds as text[])))");
            params.put("kinds", Sql.textArray(f.kinds()));
        }
        if (!f.seniorities().isEmpty()) {
            sql.append(" and (").append(pending).append("p.seniority = any(cast(:seniorities as text[])))");
            params.put("seniorities", Sql.textArray(f.seniorities()));
        }
        if (!f.fields().isEmpty()) {
            sql.append(" and (").append(pending).append("p.field = any(cast(:fields as text[])))");
            params.put("fields", Sql.textArray(f.fields()));
        }
        if (f.postedSince() != null) {
            sql.append(" and ").append(REFERENCE).append(" >= :postedSince");
            params.put("postedSince", ts(f.postedSince()));
        }
        if (f.forStudents()) {
            sql.append(" and (").append(pending).append("p.for_students)");
        }
        if (f.withSalary()) {
            sql.append(" and p.salary_text is not null");
        }
        if (f.saved()) {
            sql.append(" and m.last_feedback = 'SAVED'");
        }
    }

    private static String likeEscape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    @Override
    public FacetCounts facetCounts(UUID userId) {
        String from = " from match m join posting_embedding p on p.posting_id = m.posting_id where "
                + VISIBLE;
        java.util.function.Function<String, Map<String, Long>> group = column -> {
            Map<String, Long> out = new java.util.LinkedHashMap<>();
            jdbc.sql("select " + column + " as v, count(*) as n" + from + " and " + column
                            + " is not null group by " + column + " order by n desc, v limit 30")
                    .param("user", userId)
                    .query((rs, n) -> Map.entry(rs.getString("v"), rs.getLong("n")))
                    .list()
                    .forEach(e -> out.put(e.getKey(), e.getValue()));
            return out;
        };
        Map<String, Long> totals = new java.util.HashMap<>();
        jdbc.sql("select count(*) as total, count(*) filter (where p.for_students) as students,"
                        + " count(*) filter (where p.salary_text is not null) as salary" + from)
                .param("user", userId)
                .query((rs, n) -> Map.of("total", rs.getLong("total"), "students", rs.getLong("students"),
                        "salary", rs.getLong("salary")))
                .single()
                .forEach(totals::put);
        return new FacetCounts(group.apply("p.country"), group.apply("p.kind"), group.apply("p.seniority"),
                group.apply("p.field"), group.apply("p.remote_policy"), group.apply("p.company_name"),
                totals.getOrDefault("students", 0L), totals.getOrDefault("salary", 0L), totals.getOrDefault("total", 0L));
    }

    static String condition(Band band) {
        return switch (band) {
            case HOT -> HOT;
            case WARM -> WARM;
            case BACKLOG -> BACKLOG;
            case DEADLINE -> DEADLINE;
            case INELIGIBLE -> "false";
        };
    }

    static String condition(FitLevel fit) {
        return switch (fit) {
            case TOP -> TOP;
            case GOOD -> GOOD;
            case POSSIBLE -> POSSIBLE;
        };
    }

    private static Map<String, Object> fitParams() {
        return Map.of("topMinFit", FitLevel.TOP_MIN_FIT, "goodMinFit", FitLevel.GOOD_MIN_FIT);
    }

    private static Map<String, Object> windowParams(BandWindow window) {
        return Map.of("hotSince", ts(window.hotSince()), "warmSince", ts(window.warmSince()),
                "hotMinFit", window.hotMinFit());
    }

    private StoredMatch map(ResultSet rs) throws SQLException {
        MatchRecord match = new MatchRecord(
                rs.getObject("user_id", UUID.class),
                rs.getObject("posting_id", UUID.class),
                rs.getBoolean("eligible"),
                rs.getString("ineligible_reason"),
                nullableDouble(rs, "embedding_fit"),
                nullableDouble(rs, "ranker_score"),
                nullableDouble(rs, "llm_fit"),
                rs.getString("llm_reason"),
                nullableDouble(rs, "fit_score"),
                json.readMap(rs.getString("features")),
                json.read(rs.getString("explanation"), MatchExplanation.class),
                nullableUuid(rs, "track_id"),
                uuids(rs.getArray("bullet_ids")),
                rs.getDouble("rank_key"),
                rs.getString("scored_band"),
                instant(rs, "scored_at"),
                rs.getString("model_version"),
                rs.getString("last_feedback"));
        PostingSnapshot posting = JdbcPostingStore.map(rs);
        return new StoredMatch(match, posting, JdbcPostingStore.facets(rs, posting));
    }

    private static List<UUID> uuids(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        List<UUID> ids = new ArrayList<>();
        Arrays.stream((String[]) array.getArray()).forEach(id -> ids.add(UUID.fromString(id)));
        return ids;
    }
}
