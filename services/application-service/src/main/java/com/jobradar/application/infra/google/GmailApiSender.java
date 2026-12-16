package com.jobradar.application.infra.google;

import com.jobradar.application.application.port.GmailLinkRepository;
import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailDeliveryException.Kind;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.application.port.TokenCipher;
import com.jobradar.application.domain.GmailLink;
import com.jobradar.application.domain.OutgoingEmail;
import com.jobradar.application.infra.mail.MimeMessages;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends from the user's own Gmail with {@code users.messages.send}: the refresh token (decrypted only
 * for this call) buys a short-lived access token, and the complete MIME message goes as base64url
 * {@code raw}. The grant is {@code gmail.send} only; nothing here can read the mailbox.
 *
 * <p>Failures are classified for the double-send guard: before the request is written (no access token,
 * connection refused) nothing left, so a retry is safe; a timeout or a 5xx after writing may mean Gmail
 * has the message, so the send is UNCERTAIN and never retried automatically.
 */
public class GmailApiSender implements MailSender {

    private final GoogleOAuthClient oauth;
    private final GmailLinkRepository links;
    private final TokenCipher cipher;
    private final HttpClient http;
    private final JsonMapper json;
    private final URI gmailApi;
    private final Duration timeout;
    private final Clock clock;

    public GmailApiSender(GoogleOAuthClient oauth, GmailLinkRepository links, TokenCipher cipher, HttpClient http,
            JsonMapper json, URI gmailApi, Duration timeout, Clock clock) {
        this.oauth = oauth;
        this.links = links;
        this.cipher = cipher;
        this.http = http;
        this.json = json;
        this.gmailApi = gmailApi;
        this.timeout = timeout;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "gmail";
    }

    @Override
    public Readiness readiness(UUID userId) {
        if (!oauth.configured() || !cipher.configured()) {
            return Readiness.NOT_CONFIGURED;
        }
        return links.existsById(userId) ? Readiness.READY : Readiness.NOT_LINKED;
    }

    @Override
    public String send(UUID userId, OutgoingEmail email) {
        GmailLink link = links.findById(userId)
                .orElseThrow(() -> new MailDeliveryException(Kind.NOT_LINKED, "Gmail is not linked"));
        String refreshToken;
        try {
            refreshToken = cipher.decrypt(link.encryptedRefreshToken(), userId);
        } catch (IllegalStateException e) {
            // A changed encryption key or a tampered row: the user has to link again.
            throw new MailDeliveryException(Kind.NOT_LINKED, "the stored Gmail grant cannot be read");
        }
        String accessToken = oauth.accessToken(refreshToken);
        // Gmail sets From to the linked account (or a verified alias) itself.
        String raw = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MimeMessages.render(email, null, clock.instant()));
        HttpRequest request = HttpRequest.newBuilder(URI.create(gmailApi + "/users/me/messages/send"))
                .timeout(timeout)
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("raw", raw))))
                .build();
        HttpResponse<String> response = execute(request);
        int status = response.statusCode();
        if (status / 100 == 2) {
            String id = json.readTree(response.body()).path("id").asString("");
            return id.isBlank() ? "gmail-unknown-id" : id;
        }
        if (status == 401 || status == 403) {
            // Revoked grant or missing gmail.send scope: Gmail did not take the message.
            throw new MailDeliveryException(Kind.NOT_LINKED, "Gmail refused the request (" + status + ")");
        }
        if (status >= 500) {
            throw new MailDeliveryException(Kind.UNCERTAIN, "Gmail answered " + status + " after receiving the message");
        }
        throw new MailDeliveryException(Kind.FAILED, "Gmail rejected the message (" + status + ")");
    }

    private HttpResponse<String> execute(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpConnectTimeoutException | ConnectException e) {
            throw new MailDeliveryException(Kind.FAILED, "Gmail is unreachable", e);
        } catch (IOException e) {
            // A read timeout or a reset after the request went out: Gmail may have sent it.
            throw new MailDeliveryException(Kind.UNCERTAIN, "no answer from Gmail after sending", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MailDeliveryException(Kind.UNCERTAIN, "interrupted while sending through Gmail", e);
        }
    }
}
