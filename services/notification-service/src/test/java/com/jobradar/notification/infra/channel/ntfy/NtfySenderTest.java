package com.jobradar.notification.infra.channel.ntfy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.application.port.ChannelSender.Destination;
import com.jobradar.notification.domain.NotificationKind;
import com.jobradar.notification.infra.channel.ChannelHttp;
import com.jobradar.notification.infra.channel.StubHttpServer;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class NtfySenderTest {

    final JsonMapper json = JsonMapper.builder().build();
    final StubHttpServer server = newServer();

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void publishesJsonToTheServerRootWithTheUsersTopic() throws Exception {
        sender(null).send(applyNow(), Destination.of("sara-jobs"));

        StubHttpServer.Recorded request = server.only();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/");
        assertThat(request.header("Authorization")).isNull();
        JsonNode body = json.readTree(request.bodyText());
        assertThat(body.path("topic").asString()).isEqualTo("sara-jobs");
        assertThat(body.path("title").asString()).isEqualTo("Apply now: Backend Intern at Acme");
        assertThat(body.path("message").asString()).isEqualTo("Fit 91 · posted 12 minutes ago.");
        assertThat(body.path("priority").asInt()).isEqualTo(5);
        assertThat(body.path("click").asString()).isEqualTo("https://app.jobradar.dev/postings/1");
        assertThat(body.path("actions").get(0).path("url").asString()).isEqualTo("https://app.jobradar.dev/postings/1");
    }

    @Test
    void aSelfHostedServerGetsTheAccessToken() throws Exception {
        sender("tk_local").send(new OutboundMessage(null, NotificationKind.MATCH, "Hot match", null,
                URI.create("https://app.jobradar.dev/")), Destination.of("t"));

        StubHttpServer.Recorded request = server.only();
        assertThat(request.header("Authorization")).isEqualTo("Bearer tk_local");
        JsonNode body = json.readTree(request.bodyText());
        assertThat(body.path("priority").asInt()).isEqualTo(3);
        assertThat(body.path("message").asString()).isEqualTo("Hot match");
    }

    @Test
    void serverErrorsAreRetriedAndBadRequestsAreNot() {
        server.respond(503, "{}");
        assertThatThrownBy(() -> sender(null).send(applyNow(), Destination.of("t")))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.permanent()).isFalse());

        server.respond(400, "{}");
        assertThatThrownBy(() -> sender(null).send(applyNow(), Destination.of("t")))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.permanent()).isTrue());
    }

    @Test
    void anUnreachableServerIsATransientFailure() {
        server.close();
        assertThatThrownBy(() -> sender(null).send(applyNow(), Destination.of("t")))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.permanent()).isFalse());
    }

    private NtfySender sender(String token) {
        return new NtfySender(ChannelHttp.withDefaults(), json, new NotificationSettings.Ntfy(server.uri("/"), token));
    }

    static OutboundMessage applyNow() {
        return new OutboundMessage(UUID.randomUUID(), NotificationKind.APPLY_NOW, "Apply now: Backend Intern at Acme",
                "Fit 91 · posted 12 minutes ago.", URI.create("https://app.jobradar.dev/postings/1"));
    }

    private static StubHttpServer newServer() {
        try {
            return new StubHttpServer();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
