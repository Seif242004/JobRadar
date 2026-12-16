package com.jobradar.ingestion.application;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.Level;
import java.time.Instant;

/** Filters of {@code GET /postings}; every field is optional. */
public record PostingFilter(String q, String source, RemotePolicy remotePolicy, Level level, Instant postedAfter,
        Double minTrust, boolean includeClosed) {

    public static final PostingFilter NONE = new PostingFilter(null, null, null, null, null, null, false);
}
