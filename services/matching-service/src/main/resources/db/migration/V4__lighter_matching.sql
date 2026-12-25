-- Makes matching's copy of the catalog smaller and its reads narrower. The previous release keeps
-- working on this schema: it ignores the new columns, and pgvector casts its vectors by itself.

-- Two bytes per dimension instead of four. The fit uses the similarity's first two or three digits, far
-- above what half precision loses. Changing the type writes both tables anew, which also gives back the
-- space of old row versions. No posting, bullet or match is removed.
--
-- The nearest-neighbour index was larger than the vectors it covered and no query had used it: search
-- compares a few thousand open postings directly, which takes milliseconds.
drop index posting_embedding_hnsw;
alter table posting_embedding
    alter column embedding type halfvec(1024) using embedding::halfvec(1024),
    -- The two lines a job card shows (PostingBrief), so lists need not read the whole text. Filled with
    -- the facets, by the same backfill.
    add column brief text;
alter table bullet_embedding
    alter column embedding type halfvec(1024) using embedding::halfvec(1024);

-- The version of the eligibility rules this user's matches were last checked under.
alter table user_matching_profile add column rules_version integer;
