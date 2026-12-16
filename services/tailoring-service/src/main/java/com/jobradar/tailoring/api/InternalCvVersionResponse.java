package com.jobradar.tailoring.api;

import com.jobradar.tailoring.application.CvVersion;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A CV version for other services: who owns it and where its PDF is, inside the cluster. */
record InternalCvVersionResponse(
        UUID id,
        UUID userId,
        UUID postingId,
        UUID baseCvId,
        List<UUID> bulletIds,
        Double atsScore,
        String status,
        String pdfKey,
        String pdfUrl,
        Integer pageCount,
        Instant createdAt) {

    static InternalCvVersionResponse of(CvVersion v) {
        return new InternalCvVersionResponse(v.id(), v.userId(), v.postingId(), v.baseCvId(), v.bulletIds(),
                v.atsScore(), v.status().name(), v.pdfKey(),
                v.ready() ? "/internal/cv-versions/" + v.id() + "/pdf" : null, v.pageCount(), v.createdAt());
    }
}
