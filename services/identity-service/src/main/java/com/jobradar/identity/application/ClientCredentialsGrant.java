package com.jobradar.identity.application;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * OAuth 2.0 client-credentials grant (RFC 6749 section 4.4) for service-to-service calls. The result
 * is a closed set of outcomes; the HTTP layer turns each into the RFC's JSON shape.
 */
@Service
public class ClientCredentialsGrant {

    public static final String GRANT_TYPE = "client_credentials";

    private final ServiceClientRegistry clients;
    private final AccessTokenIssuer accessTokens;

    public ClientCredentialsGrant(ServiceClientRegistry clients, AccessTokenIssuer accessTokens) {
        this.clients = clients;
        this.accessTokens = accessTokens;
    }

    public Outcome grant(String grantType, String clientId, String clientSecret, String requestedScope) {
        // Authenticate before looking at anything else in the request, so the secret is always checked
        // (and always costs one BCrypt round) whatever grant_type the caller sends.
        var client = clients.authenticate(clientId, clientSecret).orElse(null);
        if (grantType == null || grantType.isBlank()) {
            return new Outcome.Rejected(Error.INVALID_REQUEST, "grant_type is required");
        }
        if (!GRANT_TYPE.equals(grantType)) {
            return new Outcome.Rejected(Error.UNSUPPORTED_GRANT_TYPE, "only client_credentials is supported");
        }
        if (client == null) {
            return new Outcome.Rejected(Error.INVALID_CLIENT, "client authentication failed");
        }
        Set<String> scopes = requestedScope == null || requestedScope.isBlank()
                ? client.scopes()
                : Arrays.stream(requestedScope.trim().split("\\s+")).collect(Collectors.toCollection(LinkedHashSet::new));
        if (!client.scopes().containsAll(scopes)) {
            return new Outcome.Rejected(Error.INVALID_SCOPE, "the client may request only: " + client.scopes());
        }
        IssuedToken token = accessTokens.forClient(client.id(), scopes);
        return new Outcome.Granted(token, scopes);
    }

    /** RFC 6749 section 5.2 error codes. */
    public enum Error {
        INVALID_REQUEST("invalid_request"),
        INVALID_CLIENT("invalid_client"),
        UNSUPPORTED_GRANT_TYPE("unsupported_grant_type"),
        INVALID_SCOPE("invalid_scope");

        private final String code;

        Error(String code) {
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    public sealed interface Outcome {
        record Granted(IssuedToken token, Set<String> scopes) implements Outcome {}

        record Rejected(Error error, String description) implements Outcome {}
    }
}
