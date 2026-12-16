package com.jobradar.matching.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.matching.application.port.PostingCatalog;
import com.jobradar.matching.domain.PostingSnapshot;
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
    public Optional<PostingSnapshot> find(UUID postingId) {
        PostingResponse body = Downstream.call(SERVICE, () -> {
            try {
                return http.get().uri("/internal/postings/{id}", postingId).retrieve().body(PostingResponse.class);
            } catch (HttpClientErrorException.NotFound e) {
                // 404 is an answer, not a failure: the posting does not exist (its transaction rolled back).
                return null;
            }
        });
        if (body == null || body.id() == null) {
            return Optional.empty();
        }
        return Optional.of(body.toSnapshot());
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PostingResponse(UUID id, String source, String companyName, String title, String location,
            String remotePolicy, String level, String jobType, String description, Instant postedAt,
            Instant firstSeenAt, Instant closedAt, Instant deadline, Trust trust) {

        PostingSnapshot toSnapshot() {
            return new PostingSnapshot(id, title, companyName, location, remotePolicy, level, jobType, description,
                    description == null ? 0 : description.length(), source, trust == null ? null : trust.score(),
                    deadline, postedAt, firstSeenAt, closedAt);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Trust(Double score) {}
}
