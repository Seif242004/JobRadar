package com.jobradar.ingestion.infra.jdbc;

import static com.jobradar.ingestion.infra.jdbc.Sql.enumOr;
import static com.jobradar.ingestion.infra.jdbc.Sql.instant;
import static com.jobradar.ingestion.infra.jdbc.Sql.ts;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.PostingSearch;
import com.jobradar.ingestion.application.SourceStats;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.domain.JobType;
import com.jobradar.ingestion.domain.Level;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.TrustAssessment;
import com.jobradar.ingestion.domain.TrustFlag;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPostingStore implements PostingStore {

    private static final String COLUMNS = """
            id, source, source_key, external_id, company_id, company_name, title, location, remote_policy, level,
            job_type, description, apply_url, apply_channel, apply_email, source_url, content_hash, posted_at,
            first_seen_at, last_seen_at, closed_at, close_reason, missed_runs, deadline, trust_score, trust_flags,
            submitted_by""";

    /** Dedupe looks at a handful of rows; a cap keeps a pathological URL from loading thousands. */
    private static final int MAX_CANDIDATES = 50;

    private final JdbcClient jdbc;

    JdbcPostingStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Posting> findById(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from posting where id = :id")
                .param("id", id)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public List<Posting> findByIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select " + COLUMNS + " from posting where id = any(cast(:ids as uuid[]))")
                .param("ids", Sql.uuidArray(ids))
                .query((rs, n) -> map(rs))
                .list();
    }

    @Override
    public Optional<Posting> findBySourceAndExternalId(String source, String externalId) {
        return jdbc.sql("select " + COLUMNS + " from posting where source = :source and external_id = :externalId")
                .param("source", source)
                .param("externalId", externalId)
                .query((rs, n) -> map(rs))
                .optional();
    }

    @Override
    public List<Posting> findDuplicateCandidates(String url, String sourceUrl, String contentHash, Instant hashSince) {
        List<String> urls = new ArrayList<>();
        if (url != null) {
            urls.add(url);
        }
        if (sourceUrl != null && !sourceUrl.equals(url)) {
            urls.add(sourceUrl);
        }
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new LinkedHashMap<>();
        if (!urls.isEmpty()) {
            conditions.add("apply_url = any(cast(:urls as text[])) or source_url = any(cast(:urls as text[]))");
            params.put("urls", Sql.textArray(urls));
        }
        if (contentHash != null) {
            conditions.add("(content_hash = :hash and first_seen_at >= :since)");
            params.put("hash", contentHash);
            params.put("since", ts(hashSince));
        }
        if (conditions.isEmpty()) {
            return List.of();
        }
        // A closed posting is not a duplicate target: a re-listed job after closure is a new posting.
        String sql = "select " + COLUMNS + " from posting where closed_at is null and (" + String.join(" or ", conditions)
                + ") order by first_seen_at, id limit " + MAX_CANDIDATES;
        return jdbc.sql(sql).params(params).query((rs, n) -> map(rs)).list();
    }

    @Override
    public Map<String, Listed> findListed(String source, Collection<String> externalIds) {
        Map<String, Listed> listed = new HashMap<>();
        if (externalIds.isEmpty()) {
            return listed;
        }
        // Aliases first: a posting stored under the listing's own ID replaces an older alias of it.
        jdbc.sql("""
                select a.external_id, p.id, a.listing_hash, p.source_key, p.closed_at is null as open, p.close_reason,
                       true as alias
                from posting_alias a join posting p on p.id = a.posting_id
                where a.source = :source and a.external_id = any(cast(:ids as text[]))
                union all
                select external_id, id, listing_hash, source_key, closed_at is null, close_reason, false
                from posting where source = :source and external_id = any(cast(:ids as text[]))
                order by alias desc
                """)
                .param("source", source)
                .param("ids", Sql.textArray(List.copyOf(externalIds)))
                .query(rs -> {
                    listed.put(rs.getString("external_id"), new Listed(rs.getObject("id", UUID.class),
                            rs.getString("listing_hash"), rs.getString("source_key"), rs.getBoolean("open"),
                            rs.getString("close_reason"), rs.getBoolean("alias")));
                });
        return listed;
    }

    @Override
    public void markSeen(Collection<UUID> ids, Instant seenAt) {
        if (ids.isEmpty()) {
            return;
        }
        // Neither column is indexed, so PostgreSQL updates the short in-line row in place (HOT) and
        // leaves the description, the search column and every index alone.
        jdbc.sql("""
                update posting set last_seen_at = :at, missed_runs = 0
                where id = any(cast(:ids as uuid[])) and closed_at is null
                """)
                .param("at", ts(seenAt))
                .param("ids", Sql.uuidArray(ids))
                .update();
    }

    @Override
    public void recordListing(UUID id, String fingerprint) {
        jdbc.sql("update posting set listing_hash = :hash where id = :id")
                .param("hash", fingerprint)
                .param("id", id)
                .update();
    }

    @Override
    public void recordAlias(String source, String externalId, UUID postingId, String fingerprint) {
        jdbc.sql("""
                insert into posting_alias (source, external_id, posting_id, listing_hash)
                values (:source, :externalId, :posting, :hash)
                on conflict (source, external_id) do update set
                    posting_id = excluded.posting_id, listing_hash = excluded.listing_hash
                """)
                .param("source", source)
                .param("externalId", externalId)
                .param("posting", postingId)
                .param("hash", fingerprint)
                .update();
    }

    @Override
    public void insert(Posting p) {
        jdbc.sql("""
                insert into posting (id, source, source_key, external_id, company_id, company_name, title, location,
                    remote_policy, level, job_type, description, apply_url, apply_channel, apply_email, source_url,
                    content_hash, posted_at, first_seen_at, last_seen_at, closed_at, close_reason, missed_runs, deadline,
                    trust_score, trust_flags, submitted_by)
                values (:id, :source, :sourceKey, :externalId, :companyId, :companyName, :title, :location,
                    :remotePolicy, :level, :jobType, :description, :applyUrl, :applyChannel, :applyEmail, :sourceUrl,
                    :contentHash, :postedAt, :firstSeenAt, :lastSeenAt, :closedAt, :closeReason, :missedRuns, :deadline,
                    :trustScore, cast(:trustFlags as text[]), :submittedBy)
                """)
                .params(params(p))
                .update();
    }

    @Override
    public void update(Posting p) {
        jdbc.sql("""
                update posting set source_key = :sourceKey, company_id = :companyId, company_name = :companyName,
                    title = :title, location = :location, remote_policy = :remotePolicy, level = :level,
                    job_type = :jobType, description = :description, apply_url = :applyUrl,
                    apply_channel = :applyChannel, apply_email = :applyEmail, source_url = :sourceUrl,
                    content_hash = :contentHash, posted_at = :postedAt, last_seen_at = :lastSeenAt,
                    closed_at = :closedAt, close_reason = :closeReason, missed_runs = :missedRuns, deadline = :deadline,
                    trust_score = :trustScore, trust_flags = cast(:trustFlags as text[])
                where id = :id
                """)
                .params(params(p))
                .update();
    }

    @Override
    public List<SourceStats.PerSource> countOpenBySource(Instant since) {
        return jdbc.sql("""
                select source_key, count(*) as open_jobs, count(*) filter (where first_seen_at >= :since) as new_jobs
                from posting where closed_at is null group by source_key order by source_key nulls last
                """)
                .param("since", ts(since))
                .query((rs, n) -> new SourceStats.PerSource(rs.getString("source_key"), rs.getLong("open_jobs"),
                        rs.getLong("new_jobs")))
                .list();
    }

    @Override
    public List<UUID> recordMissedRun(String sourceKey, Instant runStartedAt, int threshold) {
        return jdbc.sql("""
                update posting set missed_runs = missed_runs + 1
                where source_key = :key and closed_at is null and last_seen_at < :startedAt
                returning id, missed_runs
                """)
                .param("key", sourceKey)
                .param("startedAt", ts(runStartedAt))
                .query((rs, n) -> rs.getInt("missed_runs") >= threshold ? rs.getObject("id", UUID.class) : null)
                .list()
                .stream()
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @Override
    public boolean close(UUID id, Instant closedAt, String reason) {
        return jdbc.sql("update posting set closed_at = :at, close_reason = :reason where id = :id and closed_at is null")
                .param("id", id)
                .param("at", ts(closedAt))
                .param("reason", reason)
                .update() > 0;
    }

    @Override
    public List<UUID> findOpenPastDeadline(Instant now, int limit) {
        return jdbc.sql("""
                select id from posting where closed_at is null and deadline is not null and deadline <= :now
                order by deadline limit :limit
                """)
                .param("now", ts(now))
                .param("limit", limit)
                .query((rs, n) -> rs.getObject("id", UUID.class))
                .list();
    }

    @Override
    public List<UUID> findOpenNotSeenSince(Instant cutoff, int limit) {
        return jdbc.sql("""
                select id from posting
                where closed_at is null and submitted_by is null and last_seen_at < :cutoff
                order by last_seen_at limit :limit
                """)
                .param("cutoff", ts(cutoff))
                .param("limit", limit)
                .query((rs, n) -> rs.getObject("id", UUID.class))
                .list();
    }

    @Override
    public List<LinkToCheck> findLinksToCheck(Set<String> skipSources, Instant checkedBefore, Instant retryBefore,
            int limit) {
        // An empty "not in" list is a syntax error, so a source name no connector uses stands in for it.
        Set<String> skip = skipSources.isEmpty() ? Set.of("-") : skipSources;
        return jdbc.sql("""
                select id, apply_url, link_misses from posting
                where closed_at is null and submitted_by is null and apply_url is not null
                  and (apply_url like 'https://%' or apply_url like 'http://%')
                  and source not in (:skip)
                  and (link_checked_at is null
                       or link_checked_at < :checkedBefore
                       or (link_misses > 0 and link_checked_at < :retryBefore))
                order by link_checked_at nulls first limit :limit
                """)
                .param("skip", skip)
                .param("checkedBefore", ts(checkedBefore))
                .param("retryBefore", ts(retryBefore))
                .param("limit", limit)
                .query((rs, n) -> new LinkToCheck(rs.getObject("id", UUID.class), rs.getString("apply_url"),
                        rs.getInt("link_misses")))
                .list();
    }

    @Override
    public void recordLinkCheck(UUID id, Instant checkedAt, int misses) {
        jdbc.sql("update posting set link_checked_at = :at, link_misses = :misses where id = :id")
                .param("id", id)
                .param("at", ts(checkedAt))
                .param("misses", misses)
                .update();
    }

    @Override
    public List<Posting> search(PostingSearch s) {
        StringBuilder sql = new StringBuilder("select " + COLUMNS + " from posting where true");
        Map<String, Object> params = new LinkedHashMap<>();
        if (!s.includeClosed()) {
            sql.append(" and closed_at is null");
        }
        if (s.q() != null) {
            sql.append(" and search @@ websearch_to_tsquery('simple', :q)");
            params.put("q", s.q());
        }
        if (s.source() != null) {
            sql.append(" and source = :source");
            params.put("source", s.source());
        }
        if (s.remotePolicy() != null) {
            sql.append(" and remote_policy = :remotePolicy");
            params.put("remotePolicy", s.remotePolicy().name());
        }
        if (s.level() != null) {
            sql.append(" and level = :level");
            params.put("level", s.level().name());
        }
        if (s.postedAfter() != null) {
            // A posting with no stated date counts by when we first saw it.
            sql.append(" and coalesce(posted_at, first_seen_at) >= :postedAfter");
            params.put("postedAfter", ts(s.postedAfter()));
        }
        if (s.minTrust() != null) {
            sql.append(" and trust_score >= :minTrust");
            params.put("minTrust", s.minTrust());
        }
        if (s.afterSeenAt() != null && s.afterId() != null) {
            sql.append(" and (first_seen_at, id) < (:afterSeenAt, :afterId)");
            params.put("afterSeenAt", ts(s.afterSeenAt()));
            params.put("afterId", s.afterId());
        }
        sql.append(" order by first_seen_at desc, id desc limit :limit");
        params.put("limit", s.limit() + 1);
        return jdbc.sql(sql.toString()).params(params).query((rs, n) -> map(rs)).list();
    }

    private static Map<String, Object> params(Posting p) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("id", p.id());
        params.put("source", p.source());
        params.put("sourceKey", p.sourceKey());
        params.put("externalId", p.externalId());
        params.put("companyId", p.companyId());
        params.put("companyName", p.companyName());
        params.put("title", p.title());
        params.put("location", p.location());
        params.put("remotePolicy", p.remotePolicy().name());
        params.put("level", p.level().name());
        params.put("jobType", p.jobType().name());
        params.put("description", p.description());
        params.put("applyUrl", p.applyUrl());
        params.put("applyChannel", p.applyChannel().name());
        params.put("applyEmail", p.applyEmail());
        params.put("sourceUrl", p.sourceUrl());
        params.put("contentHash", p.contentHash());
        params.put("postedAt", ts(p.postedAt()));
        params.put("firstSeenAt", ts(p.firstSeenAt()));
        params.put("lastSeenAt", ts(p.lastSeenAt()));
        params.put("closedAt", ts(p.closedAt()));
        params.put("closeReason", p.closeReason());
        params.put("missedRuns", p.missedRuns());
        params.put("deadline", ts(p.deadline()));
        params.put("trustScore", p.trust().score());
        params.put("trustFlags", Sql.textArray(p.trust().flags().stream().map(Enum::name).toList()));
        params.put("submittedBy", p.submittedBy());
        return params;
    }

    private static Posting map(ResultSet rs) throws SQLException {
        List<TrustFlag> flags = new ArrayList<>();
        for (String flag : Sql.strings(rs, "trust_flags")) {
            TrustFlag parsed = enumOr(TrustFlag.class, flag, null);
            if (parsed != null) {
                flags.add(parsed);
            }
        }
        return new Posting(
                rs.getObject("id", UUID.class),
                rs.getString("source"),
                rs.getString("source_key"),
                rs.getString("external_id"),
                rs.getObject("company_id", UUID.class),
                rs.getString("company_name"),
                rs.getString("title"),
                rs.getString("location"),
                enumOr(RemotePolicy.class, rs.getString("remote_policy"), RemotePolicy.UNKNOWN),
                enumOr(Level.class, rs.getString("level"), Level.UNKNOWN),
                enumOr(JobType.class, rs.getString("job_type"), JobType.UNKNOWN),
                rs.getString("description"),
                rs.getString("apply_url"),
                enumOr(ApplyChannel.class, rs.getString("apply_channel"), ApplyChannel.UNKNOWN),
                rs.getString("apply_email"),
                rs.getString("source_url"),
                rs.getString("content_hash"),
                instant(rs, "posted_at"),
                instant(rs, "first_seen_at"),
                instant(rs, "last_seen_at"),
                instant(rs, "closed_at"),
                rs.getString("close_reason"),
                rs.getInt("missed_runs"),
                instant(rs, "deadline"),
                new TrustAssessment(rs.getDouble("trust_score"), flags),
                rs.getObject("submitted_by", UUID.class));
    }
}
