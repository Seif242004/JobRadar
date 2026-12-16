package com.jobradar.starter.client;

import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.security.CurrentUsers;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Adds a bearer token to outgoing service calls: the current user's own token when the call is made
 * on a user's behalf (so the callee scopes data to that user), otherwise a service token. A request
 * that already carries an Authorization header is left alone.
 */
public class BearerTokenInterceptor implements ClientHttpRequestInterceptor {

    private final Optional<ServiceTokenProvider> serviceTokens;

    public BearerTokenInterceptor(Optional<ServiceTokenProvider> serviceTokens) {
        this.serviceTokens = serviceTokens;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (!request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION)) {
            Optional<String> token = CurrentUsers.current().map(CurrentUser::token)
                    .or(() -> serviceTokens.map(ServiceTokenProvider::token));
            token.ifPresent(t -> request.getHeaders().setBearerAuth(t));
        }
        return execution.execute(request, body);
    }
}
