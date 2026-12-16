package com.jobradar.application.application.port;

import java.util.UUID;

/** tailoring-service's {@code GET /internal/cv-versions/{id}/pdf}. */
public interface CvDocuments {

    /** @throws DownstreamException when the PDF cannot be fetched (missing or tailoring unavailable) */
    byte[] pdf(UUID cvVersionId);
}
