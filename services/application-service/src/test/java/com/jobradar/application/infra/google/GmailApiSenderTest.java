package com.jobradar.application.infra.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.application.port.GmailLinkRepository;
import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailDeliveryException.Kind;
import com.jobradar.application.application.port.MailSender.Readiness;
import com.jobradar.application.domain.GmailLink;
import com.jobradar.application.domain.OutgoingEmail;
import com.jobradar.application.infra.crypto.AesGcmTokenCipher;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GmailApiSenderTest {

    private static final UUID USER = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    private static final OutgoingEmail EMAIL = new OutgoingEmail(null, "jobs@acme.example",
            "Application: Backend Engineer", "Dear team,", "CV.pdf", "%PDF-1.7".getBytes(),
            Map.of("X-JobRadar-Application-Id", "id-1"));

    private final JsonMapper json = JsonMapper.builder().build();
    private final AesGcmTokenCipher cipher = new AesGcmTokenCipher("a-test-secret-that-is-long-enough-0123456789");
    private final Links links = new Links();
    private GoogleStub google;
    private GmailApiSender sender;

    @BeforeEach
    void start() throws Exception {
        google = new GoogleStub();
        google.reply("/token", 200, "{\"access_token\":\"ya29.short\"}");
        sender = sender(Duration.ofSeconds(5));
        links.save(new GmailLink(USER, cipher.encrypt("1//refresh", USER), "gmail.send", NOW));
    }

    private GmailApiSender sender(Duration timeout) {
        GoogleOAuthClient oauth = new GoogleOAuthClient(new GoogleOAuthClient.Settings("id", "secret",
                URI.create("http://localhost/cb"), URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
                google.uri("/token"), google.uri("/revoke"), Duration.ofSeconds(5)), HttpClient.newHttpClient(), json);
        return new GmailApiSender(oauth, links, cipher, HttpClient.newHttpClient(), json, google.uri("/gmail/v1"),
                timeout, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void stop() {
        google.close();
    }

    @Test
    void sendsTheWholeMimeMessageAsBase64UrlRawWithAFreshAccessToken() throws Exception {
        google.reply("/gmail/v1/users/me/messages/send", 200, "{\"id\":\"18c2f0a1b2\",\"threadId\":\"t\"}");

        String id = sender.send(USER, EMAIL);

        assertThat(id).isEqualTo("18c2f0a1b2");
        assertThat(GoogleOAuthClientTest.form(google.to("/token").getFirst().body()))
                .containsEntry("refresh_token", "1//refresh");
        GoogleStub.Recorded send = google.to("/gmail/v1/users/me/messages/send").getFirst();
        assertThat(send.method()).isEqualTo("POST");
        assertThat(send.header("Authorization")).isEqualTo("Bearer ya29.short");
        JsonNode body = json.readTree(send.body());
        String raw = body.path("raw").asString();
        assertThat(raw).doesNotContain("+", "/", "=");
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(raw)));
        assertThat(message.getSubject()).isEqualTo("Application: Backend Engineer");
        assertThat(message.getFrom()).as("Gmail fills From with the linked account").isNull();
        assertThat(message.getHeader("X-JobRadar-Application-Id")).containsExactly("id-1");
        assertThat(((MimeMultipart) message.getContent()).getBodyPart(1).getFileName()).isEqualTo("CV.pdf");
    }

    @Test
    void classifiesGmailAnswersForTheDoubleSendGuard() {
        assertKind(401, Kind.NOT_LINKED);
        assertKind(403, Kind.NOT_LINKED);
        assertKind(400, Kind.FAILED);
        assertKind(500, Kind.UNCERTAIN);
        assertKind(503, Kind.UNCERTAIN);
    }

    @Test
    void aTimeoutAfterTheRequestWentOutIsUncertain() {
        google.slow("/gmail/v1/users/me/messages/send", 1_500);

        assertThatThrownBy(() -> sender(Duration.ofMillis(300)).send(USER, EMAIL))
                .isInstanceOfSatisfying(MailDeliveryException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNCERTAIN));
    }

    @Test
    void nothingIsSentWhenTheGrantIsGoneOrUnreadable() {
        google.reply("/token", 400, "{\"error\":\"invalid_grant\"}");
        assertThatThrownBy(() -> sender.send(USER, EMAIL)).isInstanceOfSatisfying(MailDeliveryException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.NOT_LINKED));

        links.save(new GmailLink(USER, "v1:garbage", "gmail.send", NOW));
        assertThatThrownBy(() -> sender.send(USER, EMAIL)).isInstanceOfSatisfying(MailDeliveryException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.NOT_LINKED));

        assertThatThrownBy(() -> sender.send(UUID.randomUUID(), EMAIL)).isInstanceOfSatisfying(
                MailDeliveryException.class, e -> assertThat(e.kind()).isEqualTo(Kind.NOT_LINKED));
        assertThat(google.to("/gmail/v1/users/me/messages/send")).isEmpty();
    }

    @Test
    void readinessReflectsConfigurationAndTheLink() {
        assertThat(sender.readiness(USER)).isEqualTo(Readiness.READY);
        assertThat(sender.readiness(UUID.randomUUID())).isEqualTo(Readiness.NOT_LINKED);
        GmailApiSender unconfigured = new GmailApiSender(new GoogleOAuthClient(new GoogleOAuthClient.Settings("", "",
                null, null, null, null, Duration.ofSeconds(1)), HttpClient.newHttpClient(), json), links, cipher,
                HttpClient.newHttpClient(), json, google.uri("/gmail/v1"), Duration.ofSeconds(1), Clock.systemUTC());
        assertThat(unconfigured.readiness(USER)).isEqualTo(Readiness.NOT_CONFIGURED);
    }

    private void assertKind(int status, Kind kind) {
        google.reply("/gmail/v1/users/me/messages/send", status, "{\"error\":{\"code\":" + status + "}}");
        assertThatThrownBy(() -> sender.send(USER, EMAIL)).as("HTTP %s", status)
                .isInstanceOfSatisfying(MailDeliveryException.class, e -> assertThat(e.kind()).isEqualTo(kind));
    }

    private static final class Links implements GmailLinkRepository {
        private final Map<UUID, GmailLink> rows = new HashMap<>();

        @Override
        public Optional<GmailLink> findById(UUID userId) {
            return Optional.ofNullable(rows.get(userId));
        }

        @Override
        public boolean existsById(UUID userId) {
            return rows.containsKey(userId);
        }

        @Override
        public GmailLink save(GmailLink link) {
            rows.put(link.userId(), link);
            return link;
        }

        @Override
        public void deleteById(UUID userId) {
            rows.remove(userId);
        }
    }
}
