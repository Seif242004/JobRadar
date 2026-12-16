package com.jobradar.application.infra.google;

import com.jobradar.application.application.port.GoogleAuthorization;
import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailDeliveryException.Kind;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Google's OAuth 2.0 endpoints over the JDK HTTP client: the consent URL (authorization code + PKCE,
 * {@code access_type=offline} so Google returns a refresh token), the code exchange, refresh-token to
 * access-token, and revocation. Client secret and tokens never reach a log line.
 */
public class GoogleOAuthClient implements GoogleAuthorization {

    private static final Logger log = LoggerFactory.getLogger(GoogleOAuthClient.class);

    /**
     * @param redirectUri the public callback, {@code .../applications/gmail/callback}, registered in the
     *                    Google Cloud console exactly as written here
     */
    public record Settings(String clientId, String clientSecret, URI redirectUri, URI authorizationUri, URI tokenUri,
            URI revokeUri, Duration timeout) {}

    /** The token endpoint refused or failed; {@code invalidGrant} means the user's grant is gone. */
    static final class TokenEndpointException extends RuntimeException {
        private final boolean invalidGrant;

        TokenEndpointException(String message, boolean invalidGrant) {
            super(message);
            this.invalidGrant = invalidGrant;
        }

        boolean invalidGrant() {
            return invalidGrant;
        }
    }

    private final Settings settings;
    private final HttpClient http;
    private final JsonMapper json;

    public GoogleOAuthClient(Settings settings, HttpClient http, JsonMapper json) {
        this.settings = settings;
        this.http = http;
        this.json = json;
    }

    @Override
    public boolean configured() {
        return notBlank(settings.clientId()) && notBlank(settings.clientSecret()) && settings.redirectUri() != null;
    }

    @Override
    public URI consentUrl(String state, String codeChallenge) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("client_id", settings.clientId());
        query.put("redirect_uri", settings.redirectUri().toString());
        query.put("response_type", "code");
        query.put("scope", GMAIL_SEND_SCOPE);
        // offline + consent: Google only returns a refresh token on a fresh consent.
        query.put("access_type", "offline");
        query.put("prompt", "consent");
        query.put("include_granted_scopes", "false");
        query.put("state", state);
        query.put("code_challenge", codeChallenge);
        query.put("code_challenge_method", "S256");
        return URI.create(settings.authorizationUri() + "?" + form(query));
    }

    @Override
    public Grant exchange(String code, String codeVerifier) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("code_verifier", codeVerifier);
        form.put("redirect_uri", settings.redirectUri().toString());
        form.put("client_id", settings.clientId());
        form.put("client_secret", settings.clientSecret());
        JsonNode body = token(form);
        String refreshToken = body.path("refresh_token").asString(null);
        return new Grant(refreshToken, body.path("scope").asString(""));
    }

    /**
     * A short-lived access token for one send. Nothing has been sent yet when this fails, so every
     * failure is either "relink" ({@code NOT_LINKED}) or "safe to retry" ({@code FAILED}).
     */
    public String accessToken(String refreshToken) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        form.put("client_id", settings.clientId());
        form.put("client_secret", settings.clientSecret());
        try {
            String token = token(form).path("access_token").asString("");
            if (token.isBlank()) {
                throw new MailDeliveryException(Kind.FAILED, "Google returned no access token");
            }
            return token;
        } catch (TokenEndpointException e) {
            throw new MailDeliveryException(e.invalidGrant() ? Kind.NOT_LINKED : Kind.FAILED, e.getMessage());
        }
    }

    @Override
    public void revoke(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        try {
            HttpResponse<String> response = post(settings.revokeUri(), form(Map.of("token", refreshToken)));
            if (response.statusCode() / 100 != 2) {
                // 400 invalid_token: already revoked by the user in their Google account. Fine.
                log.info("Google revoke answered {}", response.statusCode());
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Google revoke failed: {}", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private JsonNode token(Map<String, String> form) {
        HttpResponse<String> response;
        try {
            response = post(settings.tokenUri(), form(form));
        } catch (IOException e) {
            throw new TokenEndpointException("Google's token endpoint is unreachable: " + e.getMessage(), false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TokenEndpointException("interrupted while calling Google", false);
        }
        JsonNode body = parse(response.body());
        if (response.statusCode() / 100 != 2) {
            String error = body.path("error").asString("");
            // invalid_grant: the user revoked access, or the code/refresh token expired or was used.
            throw new TokenEndpointException("Google's token endpoint answered " + response.statusCode()
                    + (error.isBlank() ? "" : " (" + error + ")"), "invalid_grant".equals(error)
                    || response.statusCode() == 401);
        }
        return body;
    }

    private HttpResponse<String> post(URI uri, String form) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(settings.timeout())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode parse(String body) {
        try {
            return json.readTree(body == null || body.isBlank() ? "{}" : body);
        } catch (RuntimeException e) {
            return json.createObjectNode();
        }
    }

    static String form(Map<String, String> values) {
        return values.entrySet().stream()
                .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
