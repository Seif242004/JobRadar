package com.jobradar.tailoring.api;

import com.jobradar.tailoring.application.CvVersionQueries;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service reads (application-service attaches the PDF to an application). The starter
 * lets only tokens with scope {@code internal} through to {@code /internal/**}.
 */
@RestController
@RequestMapping("/internal/cv-versions")
class InternalCvVersionController {

    private final CvVersionQueries queries;

    InternalCvVersionController(CvVersionQueries queries) {
        this.queries = queries;
    }

    @GetMapping("/{id}")
    InternalCvVersionResponse get(@PathVariable UUID id) {
        return InternalCvVersionResponse.of(queries.getInternal(id));
    }

    @GetMapping("/{id}/pdf")
    @Operation(summary = "The PDF of a CV version, for attaching to an application")
    ResponseEntity<InputStreamResource> pdf(@PathVariable UUID id) {
        return PdfResponses.of(queries.pdfInternal(id));
    }
}
