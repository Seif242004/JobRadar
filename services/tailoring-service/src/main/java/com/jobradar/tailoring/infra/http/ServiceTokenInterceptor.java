package com.jobradar.tailoring.infra.http;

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
 * <p>Everything tailoring calls is an {@code /internal/**} endpoint (or llm-gateway, which accepts only
 * service tokens), and a user's token has no {@code internal} scope. The starter's interceptor would
 * forward the user's token during {@code POST /cv-versions}; and an on-demand run may finish on a
 * background thread after the request returned. Installed first, so the starter's interceptor sees an
 * Authorization header and leaves it alone. Without configured client credentials (a laptop without
 * identity-service) it adds nothing.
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
