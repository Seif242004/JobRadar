package com.jobradar.notification.infra.channel.telegram;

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

class TelegramSenderTest {

    static final String TOKEN = "123456:test-token";

    final JsonMapper json = JsonMapper.builder().build();
    final StubHttpServer server = newServer();
    final TelegramApi api = new TelegramApi(ChannelHttp.withDefaults(), json,
            new NotificationSettings.Telegram(TOKEN, null, server.uri("/"), false, null, null));
    final TelegramSender sender = new TelegramSender(api);

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void sendsTheMessageWithAnOpenButton() throws Exception {
        server.respond(200, "{\"ok\":true,\"result\":{}}");

        sender.send(message("https://app.jobradar.dev/postings/1"), Destination.of("424242"));

        StubHttpServer.Recorded request = server.only();
        assertThat(request.path()).isEqualTo("/bot" + TOKEN + "/sendMessage");
        JsonNode body = json.readTree(request.bodyText());
        assertThat(body.path("chat_id").asLong()).isEqualTo(424242L);
        assertThat(body.path("text").asString()).isEqualTo("Apply now: Backend Intern at Acme\n\nFit 91.");
        assertThat(body.path("reply_markup").path("inline_keyboard").get(0).get(0).path("url").asString())
                .isEqualTo("https://app.jobradar.dev/postings/1");
    }

    @Test
    void aLocalLinkGoesInTheTextBecauseTelegramRefusesSuchButtons() throws Exception {
        sender.send(message("http://localhost:5173/postings/1"), Destination.of("424242"));

        JsonNode body = json.readTree(server.only().bodyText());
        assertThat(body.has("reply_markup")).isFalse();
        assertThat(body.path("text").asString()).endsWith("\n\nhttp://localhost:5173/postings/1");
    }

    @Test
    void aBlockedBotSwitchesTheChannelOff() {
        server.respond(403, "{\"ok\":false,\"description\":\"Forbidden: bot was blocked by the user\"}");

        assertThatThrownBy(() -> sender.send(message("https://app.jobradar.dev/"), Destination.of("424242")))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.subscriptionGone()).isTrue());
    }

    @Test
    void rateLimitsAreRetried() {
        server.respond(429, "{\"ok\":false}");

        assertThatThrownBy(() -> sender.send(message("https://app.jobradar.dev/"), Destination.of("424242")))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.permanent()).isFalse());
    }

    @Test
    void getUpdatesReturnsTextMessagesAndTheNextOffset() throws Exception {
        server.respond(200, """
                {"ok":true,"result":[
                  {"update_id":10,"message":{"chat":{"id":424242},"text":"/start abcdefgh12"}},
                  {"update_id":11,"message":{"chat":{"id":7},"sticker":{}}}
                ]}""");

        TelegramApi.Updates updates = api.getUpdates(0, 0);

        assertThat(updates.nextOffset()).isEqualTo(12);
        assertThat(updates.messages()).containsExactly(new TelegramApi.IncomingMessage(10, 424242, "/start abcdefgh12"));
        assertThat(json.readTree(server.only().bodyText()).path("allowed_updates").get(0).asString()).isEqualTo("message");
    }

    @Test
    void theBotNameComesFromGetMeWhenNotConfigured() {
        server.respond(200, "{\"ok\":true,\"result\":{\"username\":\"JobRadarBot\"}}");

        assertThat(api.username()).contains("JobRadarBot");
        assertThat(api.username()).contains("JobRadarBot");
        assertThat(server.requests()).hasSize(1);
        assertThat(server.only().path()).endsWith("/getMe");
    }

    @Test
    void withoutATokenNothingIsCalled() {
        TelegramApi off = new TelegramApi(ChannelHttp.withDefaults(), json, new NotificationSettings.Telegram(
                null, null, server.uri("/"), false, null, null));

        assertThat(new TelegramSender(off).configured()).isFalse();
        assertThat(off.username()).isEmpty();
        off.reply(1, "hi");
        assertThat(server.requests()).isEmpty();
    }

    private static OutboundMessage message(String url) {
        return new OutboundMessage(UUID.randomUUID(), NotificationKind.APPLY_NOW, "Apply now: Backend Intern at Acme",
                "Fit 91.", URI.create(url));
    }

    private static StubHttpServer newServer() {
        try {
            return new StubHttpServer();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
