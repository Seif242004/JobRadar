package com.jobradar.matching.infra.http;

import com.jobradar.starter.client.ServiceTokenProvider;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Always authenticates with the service token, even inside a user's request.
 *
 * <p>Everything matching calls needs scope {@code internal}: profile-service's and ingestion-service's
 * {@code /internal/**}, llm-gateway's {@code /v1/**} and the ranker's {@code /score}. A user's token has
 * no such scope, and the starter's interceptor would forward it whenever a call happens inside a user's
 * request (semantic search embeds the query during {@code GET /search/semantic}). Installed first, so
 * the starter's interceptor sees an Authorization header and leaves it alone. Without configured client
 * credentials (a laptop without identity-service) it adds nothing.
 */
public class ServiceTokenInterceptor implements ClientHttpRequestInterceptor {

    private final Optional<ServiceTokenProvider> tokens;

    public ServiceTokenInterceptor(Optional<ServiceTokenProvider> tokens) {
        this.tokens = tokens;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (!request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION)) {
            tokens.ifPresent(provider -> request.getHeaders().setBearerAuth(provider.token()));
        }
        return execution.execute(request, body);
    }
}
