package com.jobradar.agent.application.port;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** tailoring-service, with the user's token. */
public interface TailoringApi {

    /** {@code POST /cv-versions {"postingId", "baseCvId"}} → the new CV version. */
    JsonNode createCvVersion(UUID postingId, UUID baseCvId);

    /** {@code GET /ats/{postingId}} → every base CV's ATS score for the posting. */
    JsonNode compareBaseCvs(UUID postingId);
}
