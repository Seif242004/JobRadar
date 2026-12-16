package com.jobradar.ingestion.support;

import com.jobradar.ingestion.application.IngestionRules;
import com.jobradar.ingestion.application.IngestionService;
import com.jobradar.ingestion.application.PostingCloser;
import com.jobradar.ingestion.domain.DeduplicationPolicy;
import com.jobradar.ingestion.domain.TrustScorer;
import com.jobradar.ingestion.domain.TrustWeights;
import java.time.Instant;

/** The ingestion pipeline wired over in-memory stores and a hand-moved clock. */
public final class Pipeline {

    public final MutableClock clock = new MutableClock(Instant.parse("2026-11-10T12:00:00Z"));
    public final InMemoryPostingStore postings = new InMemoryPostingStore();
    public final InMemoryCompanyStore companies = new InMemoryCompanyStore();
    public final RecordingEvents events = new RecordingEvents();
    public final IngestionRules rules = IngestionRules.defaults();
    public final IngestionService ingestion = new IngestionService(postings, companies, Postings.preparer(),
            new DeduplicationPolicy(rules.dedupeWindow()), new TrustScorer(TrustWeights.defaults()), events,
            NoTransactions.template(), clock);
    public final PostingCloser closer = new PostingCloser(postings, events, NoTransactions.template(), clock, rules);
}
