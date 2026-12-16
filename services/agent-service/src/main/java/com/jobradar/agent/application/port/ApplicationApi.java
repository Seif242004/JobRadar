package com.jobradar.agent.application.port;

import tools.jackson.databind.JsonNode;

/**
 * application-service, with the user's token. Deliberately only the two calls the agent may make:
 * there is no approve or send method, so no code path in this service can reach those endpoints.
 */
public interface ApplicationApi {

    /** {@code POST /applications {"postingId", "cvVersionId", "channel", "coverNote"}} → a PROPOSED application. */
    JsonNode propose(JsonNode body);

    /** {@code GET /applications/stats}. */
    JsonNode stats();
}
