-- Every open of the app asks which of the user's matches are still open, and counts them, twice over: once to
-- tell whether the list changed at all and once for the numbers on the tabs. Both read the whole table of
-- postings each time (436 pages, 3 ms measured with 5,500 postings). This index holds just the dates they need,
-- so only the user's own matches are looked up in it (208 pages, 0.6 ms), for about 60 bytes a posting.
create index if not exists posting_embedding_open_dates
    on posting_embedding (posting_id) include (updated_at, deadline, posted_at, first_seen_at)
    where closed_at is null;
