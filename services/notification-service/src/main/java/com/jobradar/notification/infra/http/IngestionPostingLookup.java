package com.jobradar.notification.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.domain.PostingInfo;
import com.jobradar.starter.JobRadarProperties;
import com.jobradar.starter.client.ServiceTokenProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Posting titles from ingestion-service ({@code /internal/postings}). {@code /internal/**} answers a
 * user's token with 403, so every call carries the service token, set here rather than left to the
 * starter's interceptor (which would forward a user's token if a lookup ever ran inside a user's
 * request). A missing title never stops a notification: the text then says "a new posting".
 */
@Component
class IngestionPostingLookup implements PostingLookup {

    private static final Logger log = LoggerFactory.getLogger(IngestionPostingLookup.class);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PostingDto(UUID id, String title, String companyName, String location) {}

    record BatchRequest(List<UUID> ids) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BatchResponse(List<PostingDto> items) {}

    private final RestClient http;

    @Autowired
    IngestionPostingLookup(RestClient.Builder builder, NotificationSettings settings, JobRadarProperties jobradar,
            ObjectProvider<ServiceTokenProvider> tokens) {
        this(builder, settings.ingestionUrl(), () -> jobradar.internal().configured()
                ? Optional.ofNullable(tokens.getIfAvailable()) : Optional.empty());
    }

    IngestionPostingLookup(RestClient.Builder builder, URI ingestionUrl,
            Supplier<Optional<ServiceTokenProvider>> tokens) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        ClientHttpRequestInterceptor serviceToken = (request, body, execution) -> {
            if (!request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION)) {
                tokens.get().ifPresent(provider -> request.getHeaders().setBearerAuth(provider.token()));
            }
            return execution.execute(request, body);
        };
        this.http = builder.clone().baseUrl(ingestionUrl.toString())
                // First, so the starter's interceptor finds the header set and leaves it alone.
                .requestInterceptors(list -> list.addFirst(serviceToken))
                .requestFactory(factory).build();
    }

    @Override
    public Optional<PostingInfo> find(UUID postingId) {
        try {
            return Optional.ofNullable(http.get().uri("/internal/postings/{id}", postingId).retrieve()
                    .body(PostingDto.class)).map(IngestionPostingLookup::info);
        } catch (RestClientException e) {
            log.debug("Posting {} lookup failed: {}", postingId, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Map<UUID, PostingInfo> findAll(Collection<UUID> postingIds) {
        if (postingIds.isEmpty()) {
            return Map.of();
        }
        try {
            BatchResponse response = http.post().uri("/internal/postings/batch")
                    .body(new BatchRequest(List.copyOf(postingIds))).retrieve().body(BatchResponse.class);
            Map<UUID, PostingInfo> out = new HashMap<>();
            if (response != null && response.items() != null) {
                response.items().forEach(p -> out.put(p.id(), info(p)));
            }
            return out;
        } catch (RestClientException e) {
            log.debug("Batch posting lookup failed: {}", e.getMessage());
            return Map.of();
        }
    }

    private static PostingInfo info(PostingDto p) {
        return new PostingInfo(p.id(), p.title(), p.companyName(), p.location());
    }
}
