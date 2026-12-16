package com.jobradar.ingestion.application.port;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.Level;
import java.time.Instant;
import java.util.UUID;

/**
 * Catalog query. Results are ordered by {@code first_seen_at desc, id desc}; the cursor is the last
 * row of the previous page, so postings arriving mid-scroll never shift a page.
 *
 * @param q            full-text query (web-search syntax: words, "quoted phrases", -excluded)
 * @param minTrust     lowest trust score to include
 * @param afterSeenAt  cursor: first_seen_at of the last row already shown, or null for the first page
 * @param afterId      cursor: id of that row
 * @param limit        rows to return; the store returns up to {@code limit + 1} to tell whether more exist
 */
public record PostingSearch(
        String q,
        String source,
        RemotePolicy remotePolicy,
        Level level,
        Instant postedAfter,
        Double minTrust,
        boolean includeClosed,
        Instant afterSeenAt,
        UUID afterId,
        int limit) {}
