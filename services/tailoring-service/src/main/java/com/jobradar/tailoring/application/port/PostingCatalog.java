package com.jobradar.tailoring.application.port;

import com.jobradar.tailoring.domain.Posting;
import java.util.Optional;
import java.util.UUID;

/** ingestion-service: the posting a CV is tailored for. */
public interface PostingCatalog {

    /** Empty when the posting does not exist; throws {@link DownstreamException} when the service fails. */
    Optional<Posting> find(UUID postingId);
}
