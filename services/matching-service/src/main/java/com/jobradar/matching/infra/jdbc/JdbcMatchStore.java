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
import com.jobradar.matching.application.port.MatchSort;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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

    /**
     * Saved jobs of open postings. One that has passed the user's age limit since it was saved is no longer
     * an eligible match, but it was saved to come back to, so the Saved list keeps it until it closes.
     */
    private static final String SAVED = "m.user_id = :user and p.closed_at is null and m.last_feedback = 'SAVED'";

    /** Jobs the user hid that are still open, so one hidden by mistake can be found and put back. */
    private static final String HIDDEN = "m.user_id = :user and p.closed_at is null and m.last_feedback = 'HIDDEN'";

    /**
     * Matches still to be dealt with: a band or a fit level lists and counts these. One the user skipped or
     * applied to is found under every match only, so the numbers go down as someone works through them.
     */
    private static final String WAITING = "(m.last_feedback is null or m.last_feedback = 'SAVED')";

    private static final String SELECT = """
            select m.user_id, m.posting_id, m.eligible, m.ineligible_reason, m.embedding_fit, m.ranker_score, m.llm_fit,
                   m.llm_reason, m.fit_score, m.features, m.explanation, m.track_id, m.best_bullet_ids::text[] as bullet_ids,
                   m.rank_key, m.scored_band, m.scored_at, m.model_version, m.last_feedback, %s
            from match m join posting_embedding p on p.posting_id = m.posting_id
            """.formatted(JdbcPostingStore.COLUMNS);

    /** One match, everything but the posting's text. */
    private static final String SELECT_DETAIL = SELECT.replace(JdbcPostingStore.COLUMNS, JdbcPostingStore.LIST_COLUMNS);

    /** A list row: of the explanation only the reason is shown, and the feature vector not at all. */
    private static final String SELECT_LIST = SELECT_DETAIL.replace("m.features, m.explanation,",
            "'{}' as features, jsonb_build_object('reason', m.explanation -> 'reason') as explanation,");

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
        return jdbc.sql(SELECT_DETAIL + " where m.user_id = :user and m.posting_id = :posting")
                .param("user", userId)
                .param("posting", postingId)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public List<StoredMatch> list(UUID userId, MatchFilters f, BandWindow window, Position after, int limit) {
        StringBuilder sql = new StringBuilder(SELECT_LIST).append(" where ").append(f.hidden() ? HIDDEN : f.saved() ? SAVED : VISIBLE);
        Map<String, Object> params = new HashMap<>(windowParams(window));
        params.put("user", userId);
        if (f.band() != null) {
            sql.append(" and ").append(WAITING).append(" and ").append(condition(f.band()));
        }
        if (f.fit() != null) {
            sql.append(" and ").append(WAITING).append(" and ").append(condition(f.fit()));
            params.putAll(fitParams());
        }
        if (f.trackId() != null) {
            sql.append(" and m.track_id = :trackId");
            params.put("trackId", f.trackId());
        }
        appendFacetFilters(f, sql, params);
        String key = switch (f.sort()) {
            case BEST -> "m.rank_key";
            case NEWEST -> micros(REFERENCE);
            case CLOSING -> "-" + micros("p.deadline");
        };
        if (f.sort() == MatchSort.CLOSING) {
            sql.append(" and p.deadline >= :now");
            params.put("now", ts(window.now()));
        }
        if (after != null) {
            sql.append(" and (").append(key).append(", m.posting_id) < (:key, :postingId)");
            params.put("key", after.key());
            params.put("postingId", after.postingId());
        }
        sql.append(" order by ").append(key).append(" desc, m.posting_id desc limit :limit");
        params.put("limit", limit);
        return jdbc.sql(sql.toString()).params(params).query((rs, n) -> map(rs)).list();
    }

    /** The same whole microseconds as {@link Position#of} works out. */
    private static String micros(String column) {
        return "cast(extract(epoch from " + column + ") * 1000000 as double precision)";
    }

    @Override
    public List<SavedClosing> claimSavedClosing(Instant now, Instant until) {
        return jdbc.sql("""
                update match m set closing_reminder_at = :now from posting_embedding p
                where p.posting_id = m.posting_id and m.last_feedback = 'SAVED' and m.closing_reminder_at is null
                  and p.closed_at is null and p.deadline > :now and p.deadline <= :until
                returning m.user_id, m.posting_id, p.deadline
                """)
                .param("now", ts(now))
                .param("until", ts(until))
                .query((rs, n) -> new SavedClosing(rs.getObject("user_id", UUID.class),
                        rs.getObject("posting_id", UUID.class), rs.getTimestamp("deadline").toInstant()))
                .list();
    }

    @Override
    public List<StoredMatch> visible(UUID userId) {
        return jdbc.sql(SELECT.replace(JdbcPostingStore.COLUMNS, JdbcPostingStore.COLUMNS + ", p.brief")
                        + " where " + VISIBLE)
                .param("user", userId)
                .query((rs, n) -> map(rs))
                .list();
    }

    @Override
    public List<StoredMatch> outlines(UUID userId) {
        return jdbc.sql(SELECT_LIST + " where " + VISIBLE)
                .param("user", userId)
                .query((rs, n) -> map(rs))
                .list();
    }

    private static final String PREVIOUS = """
            select %s as id, eligible, scored_band, fit_score, llm_fit, llm_reason, last_feedback is not null as rated
            from match where %s = :key and (eligible or last_feedback is not null)
            """;

    @Override
    public Map<UUID, Previous> previousByUser(UUID postingId) {
        return previous(PREVIOUS.formatted("user_id", "posting_id"), postingId);
    }

    @Override
    public Map<UUID, Previous> previousByPosting(UUID userId) {
        return previous(PREVIOUS.formatted("posting_id", "user_id"), userId);
    }

    private Map<UUID, Previous> previous(String sql, UUID key) {
        Map<UUID, Previous> previous = new HashMap<>();
        jdbc.sql(sql).param("key", key).query(rs -> {
            previous.put(rs.getObject("id", UUID.class), new Previous(rs.getBoolean("eligible"),
                    rs.getString("scored_band"), nullableDouble(rs, "fit_score"), nullableDouble(rs, "llm_fit"),
                    rs.getString("llm_reason"), rs.getBoolean("rated")));
        });
        return previous;
    }

    @Override
    public void delete(UUID userId, UUID postingId) {
        jdbc.sql("delete from match where user_id = :user and posting_id = :posting and last_feedback is null")
                .param("user", userId)
                .param("posting", postingId)
                .update();
    }

    /** Past its deadline, or older than the user's age limit: the two rules that time alone can trip. */
    private static final String EXPIRED = """
            m.eligible and p.posting_id = m.posting_id and u.user_id = m.user_id
            and (p.deadline < :now or coalesce(p.posted_at, p.first_seen_at)
                 < cast(:now as timestamptz) - make_interval(days => (u.preferences ->> 'maxPostingAgeDays')::int))""";

    @Override
    public int expire(Instant now) {
        int removed = jdbc.sql("delete from match m using posting_embedding p, user_matching_profile u where "
                        + "m.last_feedback is null and " + EXPIRED)
                .param("now", ts(now))
                .update();
        int kept = jdbc.sql("""
                update match m set eligible = false, scored_band = 'INELIGIBLE',
                    ineligible_reason = case when p.deadline < :now then 'Deadline has passed'
                        else 'Older than ' || (u.preferences ->> 'maxPostingAgeDays') || ' days' end
                from posting_embedding p, user_matching_profile u where\s""" + EXPIRED)
                .param("now", ts(now))
                .update();
        return removed + kept;
    }

    @Override
    public String stamp(UUID userId) {
        // The sum of hashes stands for which matches are visible and what the user did with each.
        return jdbc.sql("""
                select count(*) || ' ' || coalesce(extract(epoch from max(m.scored_at))::text, '')
                       || ' ' || coalesce(extract(epoch from max(p.updated_at))::text, '')
                       || ' ' || coalesce(sum(hashtextextended(m.posting_id::text || coalesce(m.last_feedback, ''), 0)), 0)
                from match m join posting_embedding p on p.posting_id = m.posting_id
                where (%s) or (%s) or (%s)
                """.formatted(VISIBLE, SAVED, HIDDEN))
                .param("user", userId)
                .query(String.class)
                .single();
    }

    @Override
    public Counts counts(UUID userId, BandWindow window, Instant startOfDay) {
        return jdbc.sql("""
                select count(*) filter (where %s) as hot, count(*) filter (where %s) as warm,
                       count(*) filter (where %s) as backlog, count(*) filter (where %s) as deadline,
                       count(*) filter (where %s) as top, count(*) filter (where %s) as good,
                       count(*) filter (where %s) as possible,
                       count(*) filter (where m.scored_band = 'HOT' and m.scored_at >= :startOfDay) as new_hot_today,
                       count(*) as every,
                       (select count(*) from match m join posting_embedding p on p.posting_id = m.posting_id
                        where %s) as saved,
                       (select count(*) from match m join posting_embedding p on p.posting_id = m.posting_id
                        where %s) as hidden
                from match m join posting_embedding p on p.posting_id = m.posting_id
                where %s
                """.formatted(waiting(HOT), waiting(WARM), waiting(BACKLOG), waiting(DEADLINE), waiting(TOP), waiting(GOOD),
                        waiting(POSSIBLE), SAVED, HIDDEN, VISIBLE))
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
                    return new Counts(perBand, perFit, rs.getLong("new_hot_today"), rs.getLong("every"),
                            rs.getLong("saved"), rs.getLong("hidden"));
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

    /** A search is a few words; more would only be work for the database. */
    private static final int MAX_WORDS = 8;

    /**
     * The facet filters. Values arrive as bind parameters only (never in the SQL text). A row whose
     * facets the backfill has not reached yet is kept rather than hidden, so a fresh deploy shows
     * everything until it catches up.
     */
    static void appendFacetFilters(MatchFilters f, StringBuilder sql, Map<String, Object> params) {
        String pending = "p.facets_version is null or ";
        if (f.text() != null) {
            // Every word has to appear, wherever it does: "kafka cairo" finds a Kafka job in Cairo.
            String[] words = f.text().split("\\s+");
            for (int i = 0; i < Math.min(words.length, MAX_WORDS); i++) {
                // lower() and like, not ilike: twenty times faster over whole descriptions (182 ms to 10 ms for 259).
                String word = " like :word" + i;
                sql.append(" and (lower(concat_ws(' ', p.title, p.company_name, p.location, p.country))").append(word)
                        .append(" or lower(p.description)").append(word).append(")");
                params.put("word" + i, "%" + likeEscape(words[i].toLowerCase(Locale.ROOT)) + "%");
            }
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
    }

    private static String likeEscape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** The facets shown as filter chips, and the posting column each reads. */
    private static final Map<String, String> FACETS = facetColumns();

    private static Map<String, String> facetColumns() {
        Map<String, String> columns = new LinkedHashMap<>();
        columns.put("country", "country");
        columns.put("kind", "kind");
        columns.put("seniority", "seniority");
        columns.put("field", "field");
        columns.put("remote", "remote_policy");
        columns.put("company", "company_name");
        return columns;
    }

    @Override
    public FacetCounts facetCounts(UUID userId) {
        // One pass over the user's matches for every count, in one round trip.
        StringBuilder sql = new StringBuilder("with v as materialized (select p.country, p.kind, p.seniority, p.field,"
                + " p.remote_policy, p.company_name, p.for_students, p.salary_text is not null as has_salary"
                + " from match m join posting_embedding p on p.posting_id = m.posting_id where " + VISIBLE + ")"
                + " select 'total' as facet, 'total' as v, count(*) as n from v"
                + " union all select 'total', 'students', count(*) from v where for_students"
                + " union all select 'total', 'salary', count(*) from v where has_salary");
        FACETS.forEach((facet, column) -> sql.append(" union all (select '").append(facet).append("', ").append(column)
                .append(", count(*) as n from v where ").append(column).append(" is not null group by ").append(column)
                .append(" order by n desc, ").append(column).append(" limit 30)"));
        Map<String, Map<String, Long>> counts = new HashMap<>();
        jdbc.sql(sql.toString()).param("user", userId).query(rs -> {
            counts.computeIfAbsent(rs.getString("facet"), k -> new LinkedHashMap<>())
                    .put(rs.getString("v"), rs.getLong("n"));
        });
        Map<String, Long> totals = counts.get("total");
        return new FacetCounts(facet(counts, "country"), facet(counts, "kind"), facet(counts, "seniority"),
                facet(counts, "field"), facet(counts, "remote"), facet(counts, "company"), totals.get("students"),
                totals.get("salary"), totals.get("total"));
    }

    /** Most common first; {@code union all} keeps each part's order, but nothing promises it. */
    private static Map<String, Long> facet(Map<String, Map<String, Long>> counts, String name) {
        Map<String, Long> sorted = new LinkedHashMap<>();
        counts.getOrDefault(name, Map.of()).entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted;
    }

    private static String waiting(String condition) {
        return WAITING + " and " + condition;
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
        return new StoredMatch(match, posting, JdbcPostingStore.facets(rs, posting), JdbcPostingStore.brief(rs, posting));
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
