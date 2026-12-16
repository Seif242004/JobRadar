package com.jobradar.ingestion.support;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.PostingPreparer;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.TrustScorer;
import com.jobradar.ingestion.domain.TrustWeights;
import java.time.Instant;

/** Builders for postings in tests. */
public final class Postings {

    /** A description long enough not to count as vague. */
    public static final String DESCRIPTION = "We are looking for a backend engineer to build and run our payment services in Java "
            + "and Spring. You will design APIs, own production systems and work closely with product and design.";

    private Postings() {}

    public static PostingPreparer preparer() {
        return new PostingPreparer(new TrustScorer(TrustWeights.defaults()), 20_000);
    }

    /** A clean ATS posting from {@code source} with the given id. */
    public static RawPosting raw(String source, String externalId, String company, String title, String applyUrl) {
        return new RawPosting(source, externalId, company, title, "Cairo, Egypt", RemotePolicy.UNKNOWN, DESCRIPTION,
                ApplyChannel.ATS, applyUrl, null, null, "Full-time");
    }

    public static RawPosting raw(String source, String externalId, String company, String title, String applyUrl,
            Instant postedAt) {
        return new RawPosting(source, externalId, company, title, "Cairo, Egypt", RemotePolicy.UNKNOWN, DESCRIPTION,
                ApplyChannel.ATS, applyUrl, null, postedAt, "Full-time");
    }

    public static RawPosting withDeadline(RawPosting raw, Instant deadline) {
        return new RawPosting(raw.source(), raw.externalId(), raw.companyName(), raw.title(), raw.location(),
                raw.remotePolicy(), raw.description(), raw.channelHint(), raw.applyUrl(), deadline, raw.postedAt(),
                raw.jobTypeHint());
    }

    public static RawPosting withTitle(RawPosting raw, String title) {
        return new RawPosting(raw.source(), raw.externalId(), raw.companyName(), title, raw.location(),
                raw.remotePolicy(), raw.description(), raw.channelHint(), raw.applyUrl(), raw.deadline(), raw.postedAt(),
                raw.jobTypeHint());
    }
}
