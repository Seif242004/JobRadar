package com.jobradar.tailoring.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.tailoring.application.port.PostingCatalog;
import com.jobradar.tailoring.domain.Posting;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** {@code GET /internal/postings/{id}} on ingestion-service (docs/v2/16-internal-apis.md). */
public class IngestionServiceClient implements PostingCatalog {

    static final String SERVICE = "ingestion-service";

    private final RestClient http;

    public IngestionServiceClient(RestClient http) {
        this.http = http;
    }

    @Override
    public Optional<Posting> find(UUID postingId) {
        PostingResponse body = Downstream.call(SERVICE, () -> {
            try {
                return http.get().uri("/internal/postings/{id}", postingId).retrieve().body(PostingResponse.class);
            } catch (HttpClientErrorException.NotFound e) {
                return null;
            }
        });
        if (body == null || body.id() == null) {
            return Optional.empty();
        }
        return Optional.of(new Posting(body.id(), body.title(), body.companyName(), body.location(), body.description(),
                body.closedAt()));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PostingResponse(UUID id, String title, String companyName, String location, String description,
            Instant closedAt) {}
}
