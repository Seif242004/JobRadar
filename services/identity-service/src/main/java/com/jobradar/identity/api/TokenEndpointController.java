package com.jobradar.identity.api;

import com.jobradar.identity.api.dto.OAuthErrorResponse;
import com.jobradar.identity.api.dto.ServiceTokenResponse;
import com.jobradar.identity.application.ClientCredentialsGrant;
import com.jobradar.identity.application.ClientCredentialsGrant.Outcome;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OAuth 2.0 token endpoint for the client-credentials grant. Clients authenticate with HTTP Basic
 * ({@code client_secret_basic}, what the starter's {@code ServiceTokenProvider} sends) or with
 * {@code client_id}/{@code client_secret} form fields ({@code client_secret_post}); using both at once
 * is rejected, as RFC 6749 section 2.3 requires. Errors use the RFC's JSON shape, not problem details,
 * because OAuth client libraries parse that shape.
 */
@RestController
public class TokenEndpointController {

    private static final String BASIC_PREFIX = "Basic ";

    private final ClientCredentialsGrant grant;

    public TokenEndpointController(ClientCredentialsGrant grant) {
        this.grant = grant;
    }

    @PostMapping(path = "/oauth2/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> token(@RequestParam MultiValueMap<String, String> form,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        String clientId = form.getFirst("client_id");
        String clientSecret = form.getFirst("client_secret");
        if (authorization != null && authorization.regionMatches(true, 0, BASIC_PREFIX, 0, BASIC_PREFIX.length())) {
            if (clientId != null || clientSecret != null) {
                return error(HttpStatus.BAD_REQUEST, ClientCredentialsGrant.Error.INVALID_REQUEST,
                        "use either HTTP Basic or form credentials, not both");
            }
            String[] credentials = decodeBasic(authorization.substring(BASIC_PREFIX.length()));
            if (credentials == null) {
                return error(HttpStatus.UNAUTHORIZED, ClientCredentialsGrant.Error.INVALID_CLIENT,
                        "malformed Basic credentials");
            }
            clientId = credentials[0];
            clientSecret = credentials[1];
        }

        Outcome outcome = grant.grant(form.getFirst("grant_type"), clientId, clientSecret, form.getFirst("scope"));
        return switch (outcome) {
            case Outcome.Granted granted -> ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.PRAGMA, "no-cache")
                    .body(new ServiceTokenResponse(granted.token().value(), "Bearer",
                            granted.token().expiresInSeconds(), String.join(" ", granted.scopes())));
            case Outcome.Rejected rejected -> error(statusOf(rejected.error()), rejected.error(), rejected.description());
        };
    }

    private static HttpStatus statusOf(ClientCredentialsGrant.Error error) {
        return error == ClientCredentialsGrant.Error.INVALID_CLIENT ? HttpStatus.UNAUTHORIZED : HttpStatus.BAD_REQUEST;
    }

    private static ResponseEntity<OAuthErrorResponse> error(HttpStatus status, ClientCredentialsGrant.Error error,
            String description) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == HttpStatus.UNAUTHORIZED) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"jobradar\"");
        }
        return response.body(new OAuthErrorResponse(error.code(), description));
    }

    /** RFC 6749 section 2.3.1: id and secret are form-urlencoded before being joined with a colon. */
    private static String[] decodeBasic(String encoded) {
        try {
            String decoded = new String(Base64.getDecoder().decode(encoded.trim()), StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            if (colon < 0) {
                return null;
            }
            return new String[] {
                URLDecoder.decode(decoded.substring(0, colon), StandardCharsets.UTF_8),
                URLDecoder.decode(decoded.substring(colon + 1), StandardCharsets.UTF_8)
            };
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
