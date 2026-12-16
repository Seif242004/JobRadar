package com.jobradar.agent.application.port;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** ingestion-service's catalog, read with the user's token. */
public interface IngestionApi {

    /** {@code GET /postings/{id}}: the posting, description included. */
    JsonNode posting(UUID postingId);
}
