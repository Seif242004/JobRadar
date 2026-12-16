package com.jobradar.agent.application.port;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * matching-service, called with the user's own token (the service scopes every query to its subject).
 * Bodies are returned as JSON so the tools can pass on what they need without mirroring every field.
 */
public interface MatchingApi {

    /** {@code GET /search/semantic?q=&limit=} → {@code {"items": [...]}}. */
    JsonNode search(String query, int limit);

    /** {@code GET /matches?band=&limit=} → a cursor page of match summaries. */
    JsonNode listMatches(String band, int limit);

    /** {@code GET /matches/{postingId}} → the match with its explanation. */
    JsonNode match(UUID postingId);

    /** {@code POST /matches/{postingId}/feedback {"kind"}} → the feedback receipt. */
    JsonNode recordFeedback(UUID postingId, String kind);
}
