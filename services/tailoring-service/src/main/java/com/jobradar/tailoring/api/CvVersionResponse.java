package com.jobradar.tailoring.api;

import com.jobradar.tailoring.application.CvVersion;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A CV version as the web app reads it ({@code frontend/src/api/tailoring.ts}). {@code pdfUrl} is the
 * gateway path of the PDF once it exists; the text of the CV is never sent, only the bullet IDs.
 */
record CvVersionResponse(
        UUID id,
        UUID postingId,
        UUID baseCvId,
        List<UUID> bulletIds,
        String headline,
        Double atsScore,
        List<String> matchedKeywords,
        List<String> missingKeywords,
        String pdfUrl,
        Integer pageCount,
        String status,
        String error,
        String selectionMethod,
        String trigger,
        String postingTitle,
        String companyName,
        Instant createdAt,
        Instant updatedAt) {

    static final String PUBLIC_PDF_PATH = "/api/cv/%s/pdf";

    static CvVersionResponse of(CvVersion v) {
        return new CvVersionResponse(v.id(), v.postingId(), v.baseCvId(), v.bulletIds(), v.headline(), v.atsScore(),
                v.matchedKeywords(), v.missingKeywords(), v.ready() ? PUBLIC_PDF_PATH.formatted(v.id()) : null,
                v.pageCount(), v.status().name(), v.error(),
                v.selectionMethod() == null ? null : v.selectionMethod().name(), v.trigger().name(), v.postingTitle(),
                v.companyName(), v.createdAt(), v.updatedAt());
    }
}
