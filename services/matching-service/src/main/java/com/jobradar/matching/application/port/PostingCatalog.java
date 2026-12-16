package com.jobradar.matching.application.port;

import com.jobradar.matching.domain.PostingSnapshot;
import java.util.Optional;
import java.util.UUID;

/** ingestion-service: the posting catalog. */
public interface PostingCatalog {

    /**
     * The posting with its full description; empty when ingestion does not know it.
     *
     * @throws DownstreamException when ingestion cannot answer
     */
    Optional<PostingSnapshot> find(UUID postingId);
}
