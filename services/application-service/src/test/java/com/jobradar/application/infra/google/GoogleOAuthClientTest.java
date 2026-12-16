package com.jobradar.application.infra.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.application.port.GoogleAuthorization.Grant;
import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailDeliveryException.Kind;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GoogleOAuthClientTest {

    private GoogleStub google;
    private GoogleOAuthClient client;

    @BeforeEach
    void start() throws Exception {
        google = new GoogleStub();
        client = client("client-id", "client-secret");
    }

    @AfterEach
    void stop() {
        google.close();
    }

    private GoogleOAuthClient client(String id, String secret) {
        return new GoogleOAuthClient(new GoogleOAuthClient.Settings(id, secret,
                URI.create("http://localhost:8080/api/applications/gmail/callback"),
                URI.create("https://accounts.google.com/o/oauth2/v2/auth"), google.uri("/token"), google.uri("/revoke"),
                Duration.ofSeconds(5)), HttpClient.newHttpClient(), JsonMapper.builder().build());
    }

    @Test
    void theConsentUrlAsksForGmailSendOnlyWithPkceAndOfflineAccess() {
        Map<String, String> query = query(client.consentUrl("state-123", "challenge-abc"));

        assertThat(query).containsEntry("client_id", "client-id")
                .containsEntry("redirect_uri", "http://localhost:8080/api/applications/gmail/callback")
                .containsEntry("response_type", "code")
                .containsEntry("scope", "https://www.googleapis.com/auth/gmail.send")
                .containsEntry("access_type", "offline")
                .containsEntry("prompt", "consent")
                .containsEntry("state", "state-123")
                .containsEntry("code_challenge", "challenge-abc")
                .containsEntry("code_challenge_method", "S256");
        assertThat(client.consentUrl("s", "c").toString()).startsWith("https://accounts.google.com/o/oauth2/v2/auth?");
    }

    @Test
    void exchangesTheCodeWithTheVerifier() {
        google.reply("/token", 200,
                "{\"access_token\":\"at\",\"refresh_token\":\"1//rt\",\"scope\":\"https://www.googleapis.com/auth/gmail.send\"}");

        Grant grant = client.exchange("auth-code", "verifier-xyz");

        assertThat(grant.refreshToken()).isEqualTo("1//rt");
        assertThat(grant.scope()).isEqualTo("https://www.googleapis.com/auth/gmail.send");
        GoogleStub.Recorded request = google.to("/token").getFirst();
        assertThat(request.header("Content-Type")).isEqualTo("application/x-www-form-urlencoded");
        assertThat(form(request.body())).containsEntry("grant_type", "authorization_code")
                .containsEntry("code", "auth-code").containsEntry("code_verifier", "verifier-xyz")
                .containsEntry("client_secret", "client-secret");
    }

    @Test
    void aRevokedGrantMeansRelinkAndOtherTokenFailuresAreRetryable() {
        google.reply("/token", 400, "{\"error\":\"invalid_grant\"}");
        assertThatThrownBy(() -> client.accessToken("1//rt")).isInstanceOfSatisfying(MailDeliveryException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.NOT_LINKED));

        google.reply("/token", 503, "");
        assertThatThrownBy(() -> client.accessToken("1//rt")).isInstanceOfSatisfying(MailDeliveryException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.FAILED));

        google.reply("/token", 200, "{\"access_token\":\"ya29.token\"}");
        assertThat(client.accessToken("1//rt")).isEqualTo("ya29.token");
        assertThat(form(google.to("/token").getLast().body())).containsEntry("grant_type", "refresh_token")
                .containsEntry("refresh_token", "1//rt");
    }

    @Test
    void revokeIsBestEffort() {
        google.reply("/revoke", 400, "{\"error\":\"invalid_token\"}");
        client.revoke("1//rt");
        client.revoke(null);

        assertThat(google.to("/revoke")).hasSize(1);
        assertThat(form(google.to("/revoke").getFirst().body())).containsEntry("token", "1//rt");
    }

    @Test
    void isOnlyConfiguredWithClientIdAndSecret() {
        assertThat(client.configured()).isTrue();
        assertThat(client("", "secret").configured()).isFalse();
        assertThat(client("id", null).configured()).isFalse();
    }

    static Map<String, String> query(URI uri) {
        return form(uri.getRawQuery());
    }

    static Map<String, String> form(String encoded) {
        return Arrays.stream(encoded.split("&")).map(p -> p.split("=", 2)).collect(Collectors.toMap(
                p -> URLDecoder.decode(p[0], StandardCharsets.UTF_8),
                p -> URLDecoder.decode(p.length > 1 ? p[1] : "", StandardCharsets.UTF_8)));
    }
}
