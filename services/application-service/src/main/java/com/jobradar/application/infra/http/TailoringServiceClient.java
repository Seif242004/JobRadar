package com.jobradar.application.infra.http;

import com.jobradar.application.application.port.CvDocuments;
import com.jobradar.application.application.port.DownstreamException;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** {@code GET /internal/cv-versions/{id}/pdf} on tailoring-service: the CV attached to an email application. */
public class TailoringServiceClient implements CvDocuments {

    static final String SERVICE = "tailoring-service";

    private final RestClient http;

    public TailoringServiceClient(RestClient http) {
        this.http = http;
    }

    @Override
    public byte[] pdf(UUID cvVersionId) {
        byte[] pdf = Downstream.call(SERVICE, () -> http.get().uri("/internal/cv-versions/{id}/pdf", cvVersionId)
                .accept(MediaType.APPLICATION_PDF).retrieve().body(byte[].class));
        // Sending an application without its CV would be worse than not sending it.
        if (pdf == null || pdf.length == 0) {
            throw new DownstreamException(SERVICE, "returned an empty PDF for CV version " + cvVersionId, null);
        }
        return pdf;
    }
}
