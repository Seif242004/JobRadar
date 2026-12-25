-- Makes an hourly refresh cheap for postings that did not change (ListingFingerprint), and the catalog
-- smaller. Expand-only for the code: an older release ignores the new column and table, and its search
-- still finds postings by title, company and place.

-- A digest of the posting's own listing. Null until its source is read again after this migration.
alter table posting add column listing_hash text;

-- Listings of another source that were merged into a posting, so the next run recognises them without
-- looking for duplicates again.
create table posting_alias (
    source       text not null,
    external_id  text not null,
    posting_id   uuid not null references posting (id) on delete cascade,
    listing_hash text not null,
    primary key (source, external_id)
);
create index posting_alias_posting on posting_alias (posting_id);

-- The search column indexed every word of every description, about as large as the descriptions
-- themselves. Search now covers title, company and location. Adding a stored column writes the table
-- anew, which also gives back the space that hourly rewrites left behind. No posting is removed.
drop index posting_search;
alter table posting drop column search;
-- Room on each page to mark a row as seen in place, without touching any index.
alter table posting set (fillfactor = 85);
alter table posting add column search tsvector generated always as (
    setweight(to_tsvector('simple', coalesce(title, '')), 'A')
    || setweight(to_tsvector('simple', coalesce(company_name, '')), 'B')
    || setweight(to_tsvector('simple', coalesce(location, '')), 'C')) stored;
create index posting_search on posting using gin (search);
