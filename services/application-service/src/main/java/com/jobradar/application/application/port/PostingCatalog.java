package com.jobradar.application.application.port;

import com.jobradar.application.domain.PostingFacts;
import java.util.Optional;
import java.util.UUID;

/** ingestion-service's {@code GET /internal/postings/{id}}. */
public interface PostingCatalog {

    /** Empty when the posting does not exist; throws {@link DownstreamException} when ingestion cannot answer. */
    Optional<PostingFacts> find(UUID postingId);
}
