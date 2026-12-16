package com.jobradar.application.infra.http;

import com.jobradar.starter.client.ServiceTokenProvider;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Calls to {@code /internal/**} need a client-credentials token with scope {@code internal}. The starter
 * forwards the end user's token whenever a call happens inside a user's request (approving does), and
 * a user token is refused there, so these clients always present the service token instead. The user
 * is never trusted to pick the data: every internal path names the user id taken from the verified JWT.
 */
public final class ServiceTokenInterceptor implements ClientHttpRequestInterceptor {

    private final Optional<ServiceTokenProvider> tokens;

    public ServiceTokenInterceptor(Optional<ServiceTokenProvider> tokens) {
        this.tokens = tokens;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        tokens.ifPresent(provider -> request.getHeaders().setBearerAuth(provider.token()));
        return execution.execute(request, body);
    }
}
