package com.jobradar.tailoring.api;

import com.jobradar.tailoring.application.CvVersionQueries;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Streams a stored PDF; it is personal data, so no shared cache may keep it. */
final class PdfResponses {

    private PdfResponses() {}

    static ResponseEntity<InputStreamResource> of(CvVersionQueries.Pdf pdf) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(pdf.filename()).build().toString())
                .body(new InputStreamResource(pdf.content()));
    }
}
