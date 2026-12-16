package com.jobradar.ingestion.infra.source;

import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.RawPosting;
import java.util.Optional;

/** Reads one job of a known ATS through its public API, for job links the user pastes. */
public interface AtsJobSource {

    /** The ATS this reads, as {@link com.jobradar.ingestion.domain.AtsDetector#detectJob} names it. */
    String atsType();

    /** The job, or empty when the ATS does not know it (closed or a wrong ID). */
    Optional<RawPosting> fetchJob(AtsJobRef ref, int perMinute);
}
