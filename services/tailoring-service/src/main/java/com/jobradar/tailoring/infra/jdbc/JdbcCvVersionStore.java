package com.jobradar.tailoring.infra.jdbc;

import com.jobradar.tailoring.application.CvVersion;
import com.jobradar.tailoring.application.TailoredCv;
import com.jobradar.tailoring.application.port.CvVersionStore;
import com.jobradar.tailoring.domain.CvVersionStatus;
import com.jobradar.tailoring.domain.SelectionMethod;
import com.jobradar.tailoring.domain.TailorTrigger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class JdbcCvVersionStore implements CvVersionStore {

    private static final String COLUMNS = """
            id, user_id, posting_id, base_cv_id, bullet_ids, headline, ats_score, matched_keywords, missing_keywords,
            pdf_key, page_count, renderer, status, error, selection_method, model, trigger, posting_title,
            company_name, created_at, updated_at""";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcCvVersionStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void insert(CvVersion v) {
        jdbc.sql("""
                insert into cv_version (id, user_id, posting_id, base_cv_id, bullet_ids, status, trigger,
                                        posting_title, company_name, created_at, updated_at)
                values (:id, :user, :posting, :baseCv, cast(:bullets as uuid[]), :status, :trigger,
                        :title, :company, :created, :updated)
                """)
                .param("id", v.id())
                .param("user", v.userId())
                .param("posting", v.postingId())
                .param("baseCv", v.baseCvId())
                .param("bullets", Sql.uuidArray(v.bulletIds()))
                .param("status", v.status().name())
                .param("trigger", v.trigger().name())
                .param("title", v.postingTitle())
                .param("company", v.companyName())
                .param("created", Sql.ts(v.createdAt()))
                .param("updated", Sql.ts(v.updatedAt()))
                .update();
    }

    @Override
    public CvVersion markReady(UUID id, TailoredCv r, Instant at) {
        jdbc.sql("""
                update cv_version
                   set status = 'READY', error = null, base_cv_id = :baseCv, bullet_ids = cast(:bullets as uuid[]),
                       headline = :headline, ats_score = :ats, matched_keywords = cast(:matched as text[]),
                       missing_keywords = cast(:missing as text[]), pdf_key = :pdfKey, page_count = :pages,
                       renderer = :renderer, selection_method = :method, model = :model,
                       validator_report = cast(:report as jsonb), updated_at = :at
                 where id = :id
                """)
                .param("id", id)
                .param("baseCv", r.baseCvId())
                .param("bullets", Sql.uuidArray(r.bulletIds()))
                .param("headline", r.headline())
                .param("ats", r.ats().score())
                .param("matched", Sql.textArray(r.ats().matched()))
                .param("missing", Sql.textArray(r.ats().missing()))
                .param("pdfKey", r.pdfKey())
                .param("pages", r.pageCount())
                .param("renderer", r.renderer())
                .param("method", r.method().name())
                .param("model", r.model())
                .param("report", json.writeValueAsString(report(r)))
                .param("at", Sql.ts(at))
                .update();
        return find(id).orElseThrow(() -> new IllegalStateException("cv_version " + id + " vanished"));
    }

    @Override
    public CvVersion markFailed(UUID id, String error, Instant at) {
        jdbc.sql("update cv_version set status = 'FAILED', error = :error, updated_at = :at where id = :id")
                .param("id", id)
                .param("error", error)
                .param("at", Sql.ts(at))
                .update();
        return find(id).orElseThrow(() -> new IllegalStateException("cv_version " + id + " vanished"));
    }

    @Override
    public Optional<CvVersion> find(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from cv_version where id = :id")
                .param("id", id)
                .query(JdbcCvVersionStore::map)
                .optional();
    }

    @Override
    public boolean hasLiveVersion(UUID userId, UUID postingId, Instant pendingSince) {
        return jdbc.sql("""
                select exists (
                    select 1 from cv_version
                     where user_id = :user and posting_id = :posting
                       and (status = 'READY' or (status = 'PENDING' and created_at >= :since)))
                """)
                .param("user", userId)
                .param("posting", postingId)
                .param("since", Sql.ts(pendingSince))
                .query(Boolean.class)
                .single();
    }

    @Override
    public List<CvVersion> list(UUID userId, UUID postingId, UUID afterId, int limit) {
        // IDs are UUIDv7, so "id < :after" is "created before the last row of the previous page".
        return jdbc.sql("select " + COLUMNS + """
                 from cv_version
                 where user_id = :user
                   and (cast(:posting as uuid) is null or posting_id = :posting)
                   and (cast(:after as uuid) is null or id < :after)
                 order by id desc
                 limit :limit
                """)
                .param("user", userId)
                .param("posting", postingId)
                .param("after", afterId)
                .param("limit", limit)
                .query(JdbcCvVersionStore::map)
                .list();
    }

    @Override
    public int deleteByUser(UUID userId) {
        return jdbc.sql("delete from cv_version where user_id = :user").param("user", userId).update();
    }

    /** Audit trail of the run: how the bullets were chosen and what the ATS check found. */
    private static Map<String, Object> report(TailoredCv r) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("method", r.method().name());
        report.put("fallbackReason", r.fallbackReason());
        report.put("droppedBullets", r.droppedBullets());
        report.put("keywordCoverage", r.ats().keywordCoverage());
        report.put("sectionsMissing", r.ats().sectionsMissing());
        return report;
    }

    private static CvVersion map(ResultSet rs, int row) throws SQLException {
        String method = rs.getString("selection_method");
        return new CvVersion(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getObject("posting_id", UUID.class),
                rs.getObject("base_cv_id", UUID.class),
                Sql.uuids(rs, "bullet_ids"),
                rs.getString("headline"),
                Sql.score(rs, "ats_score"),
                Sql.strings(rs, "matched_keywords"),
                Sql.strings(rs, "missing_keywords"),
                rs.getString("pdf_key"),
                Sql.nullableInt(rs, "page_count"),
                rs.getString("renderer"),
                CvVersionStatus.valueOf(rs.getString("status")),
                rs.getString("error"),
                method == null ? null : SelectionMethod.valueOf(method),
                rs.getString("model"),
                TailorTrigger.valueOf(rs.getString("trigger")),
                rs.getString("posting_title"),
                rs.getString("company_name"),
                Sql.instant(rs, "created_at"),
                Sql.instant(rs, "updated_at"));
    }
}
