package com.jobradar.starter.client;

import com.jobradar.starter.JobRadarProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Fetches and caches an OAuth2 client-credentials token from identity-service for background work
 * (Kafka consumers, schedulers) that calls other services without a user. The token is refreshed
 * one minute before it expires; concurrent callers share one refresh.
 */
public class ServiceTokenProvider {

    private static final Duration REFRESH_MARGIN = Duration.ofMinutes(1);

    private final JobRadarProperties.Internal config;
    private final RestClient http;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile String token;
    private volatile Instant expiresAt = Instant.EPOCH;

    public ServiceTokenProvider(JobRadarProperties.Internal config, RestClient.Builder builder, Clock clock) {
        this.config = config;
        // A plain client: the propagation interceptor must never call back into this provider.
        this.http = builder.clone().requestInterceptors(list -> list.clear()).build();
        this.clock = clock;
    }

    public String token() {
        if (token != null && clock.instant().isBefore(expiresAt.minus(REFRESH_MARGIN))) {
            return token;
        }
        lock.lock();
        try {
            if (token == null || !clock.instant().isBefore(expiresAt.minus(REFRESH_MARGIN))) {
                refresh();
            }
            return token;
        } finally {
            lock.unlock();
        }
    }

    private void refresh() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("scope", "internal");
        @SuppressWarnings("unchecked")
        Map<String, Object> body = http.post()
                .uri(config.tokenUri())
                .headers(h -> h.setBasicAuth(config.clientId(), config.clientSecret()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
        if (body == null || body.get("access_token") == null) {
            throw new IllegalStateException("identity-service returned no access_token");
        }
        token = String.valueOf(body.get("access_token"));
        long expiresIn = body.get("expires_in") instanceof Number n ? n.longValue() : 300;
        expiresAt = clock.instant().plusSeconds(expiresIn);
    }
}
