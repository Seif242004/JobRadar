-- What job seekers filter on (docs/v2/18-job-sources.md, "Filters"), read once from each posting by
-- PostingFacets when it is indexed. facets_version is null for rows stored before this migration; the
-- backfill at startup fills them, and re-reads every row when the rules' version goes up.
alter table posting_embedding
    add column kind           text,
    add column seniority      text,
    add column field          text,
    add column for_students   boolean not null default false,
    add column salary_text    text,
    add column country        text,
    add column facets_version integer;

create index posting_embedding_facets_todo on posting_embedding (posting_id) where facets_version is null;
