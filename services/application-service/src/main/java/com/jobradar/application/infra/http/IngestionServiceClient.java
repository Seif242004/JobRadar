package com.jobradar.application.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.application.application.port.PostingCatalog;
import com.jobradar.application.domain.PostingFacts;
import com.jobradar.contracts.events.ApplyChannel;
import java.time.Instant;
import java.util.Arrays;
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
    public Optional<PostingFacts> find(UUID postingId) {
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
        return Optional.of(new PostingFacts(body.id(), body.title(), body.companyName(), body.source(),
                channel(body.applyChannel()), body.applyUrl(), body.applyEmail(), body.closedAt()));
    }

    /** A channel this version does not know (a newer ingestion-service) is treated as UNKNOWN, not an error. */
    static ApplyChannel channel(String value) {
        return Arrays.stream(ApplyChannel.values()).filter(c -> c.name().equalsIgnoreCase(value)).findFirst()
                .orElse(ApplyChannel.UNKNOWN);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PostingResponse(UUID id, String source, String companyName, String title, String applyUrl,
            String applyChannel, String applyEmail, Instant closedAt) {}
}
