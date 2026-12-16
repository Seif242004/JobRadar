package com.jobradar.notification.infra.channel.webpush;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.application.port.ChannelSender.Destination;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.notification.infra.channel.ChannelHttp;
import com.jobradar.notification.infra.channel.StubHttpServer;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class WebPushSenderTest {

    static final Pattern VAPID = Pattern.compile("vapid t=([^,]+), k=(.+)");

    final JsonMapper json = JsonMapper.builder().build();
    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final StubHttpServer pushService = newServer();
    final KeyPair serverKeys = P256.generate();
    final String vapidPublic = P256.base64url(P256.encode((ECPublicKey) serverKeys.getPublic()));
    final NotificationSettings.WebPush settings = new NotificationSettings.WebPush(vapidPublic,
            P256.base64url(P256.encode((ECPrivateKey) serverKeys.getPrivate())), "mailto:ops@jobradar.dev",
            List.of("localhost"), Duration.ofHours(6));
    final WebPushSender sender = new WebPushSender(ChannelHttp.withDefaults(), json, settings,
            new VapidSigner(settings.publicKey(), settings.privateKey(), settings.subject(), clock), new Aes128Gcm());

    final KeyPair browser = P256.generate();
    final byte[] browserPublic = P256.encode((ECPublicKey) browser.getPublic());
    final byte[] auth = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);

    @AfterEach
    void stop() {
        pushService.close();
    }

    @Test
    void postsAnEncryptedPayloadTheBrowserCanReadWithAValidVapidToken() throws Exception {
        pushService.respond(201, "");
        UUID id = UUID.randomUUID();
        URI endpoint = pushService.uri("/push/sub-123");

        sender.send(new OutboundMessage(id, NotificationKind.APPLY_NOW, "Apply now: Backend Intern at Acme", "Fit 91.",
                URI.create("https://app.jobradar.dev/postings/1")), destination(endpoint));

        StubHttpServer.Recorded request = pushService.only();
        assertThat(request.path()).isEqualTo("/push/sub-123");
        assertThat(request.header("Content-Encoding")).isEqualTo("aes128gcm");
        assertThat(request.header("TTL")).isEqualTo("21600");
        assertThat(request.header("Urgency")).isEqualTo("high");

        Matcher vapid = VAPID.matcher(request.header("Authorization"));
        assertThat(vapid.matches()).isTrue();
        assertThat(vapid.group(2)).isEqualTo(vapidPublic);
        String[] jwt = vapid.group(1).split("\\.");
        assertThat(jwt).hasSize(3);
        Signature es256 = Signature.getInstance("SHA256withECDSAinP1363Format");
        es256.initVerify(P256.publicKey(P256.base64url(vapid.group(2))));
        es256.update((jwt[0] + "." + jwt[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(es256.verify(P256.base64url(jwt[2]))).isTrue();
        JsonNode header = json.readTree(new String(P256.base64url(jwt[0]), StandardCharsets.UTF_8));
        assertThat(header.path("alg").asString()).isEqualTo("ES256");
        JsonNode claims = json.readTree(new String(P256.base64url(jwt[1]), StandardCharsets.UTF_8));
        assertThat(claims.path("aud").asString()).isEqualTo("http://" + endpoint.getRawAuthority());
        assertThat(claims.path("sub").asString()).isEqualTo("mailto:ops@jobradar.dev");
        assertThat(claims.path("exp").asLong()).isEqualTo(clock.instant().plus(Duration.ofHours(12)).getEpochSecond());

        byte[] plaintext = Aes128Gcm.decrypt(request.body(), (ECPrivateKey) browser.getPrivate(), browserPublic, auth);
        JsonNode payload = json.readTree(new String(plaintext, StandardCharsets.UTF_8));
        assertThat(payload.path("title").asString()).isEqualTo("Apply now: Backend Intern at Acme");
        assertThat(payload.path("body").asString()).isEqualTo("Fit 91.");
        assertThat(payload.path("url").asString()).isEqualTo("https://app.jobradar.dev/postings/1");
        assertThat(payload.path("kind").asString()).isEqualTo("APPLY_NOW");
        assertThat(payload.path("id").asString()).isEqualTo(id.toString());
    }

    @Test
    void anExpiredSubscriptionSwitchesTheChannelOff() {
        pushService.respond(410, "");

        assertThatThrownBy(() -> sender.send(match(), destination(pushService.uri("/push/gone"))))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.subscriptionGone()).isTrue());
    }

    @Test
    void neverPostsOutsideTheAllowedPushServices() {
        assertThatThrownBy(() -> sender.send(match(), destination(URI.create("https://attacker.example/x"))))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.subscriptionGone()).isTrue());
        assertThat(pushService.requests()).isEmpty();
    }

    @Test
    void aBrowserKeyOffTheCurveSwitchesTheChannelOff() {
        byte[] bogus = new byte[65];
        bogus[0] = 0x04;
        bogus[1] = 1;

        assertThatThrownBy(() -> sender.send(match(), new Destination(pushService.uri("/push/x").toString(),
                P256.base64url(bogus), P256.base64url(auth))))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.subscriptionGone()).isTrue());
        assertThat(pushService.requests()).isEmpty();
    }

    @Test
    void offWithoutVapidKeys() {
        WebPushSender off = new WebPushSender(ChannelHttp.withDefaults(), json, settings, null, new Aes128Gcm());

        assertThat(off.configured()).isFalse();
        assertThat(off.publicKey()).isEmpty();
        assertThat(sender.publicKey()).contains(vapidPublic);
    }

    private Destination destination(URI endpoint) {
        return new Destination(endpoint.toString(), P256.base64url(browserPublic), P256.base64url(auth));
    }

    private static OutboundMessage match() {
        return new OutboundMessage(UUID.randomUUID(), NotificationKind.MATCH, "Hot match", null,
                URI.create("https://app.jobradar.dev/"));
    }

    private static StubHttpServer newServer() {
        try {
            return new StubHttpServer();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
