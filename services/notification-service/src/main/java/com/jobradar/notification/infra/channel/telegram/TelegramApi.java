package com.jobradar.notification.infra.channel.telegram;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.port.TelegramBot;
import com.jobradar.notification.infra.channel.ChannelHttp;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The few Bot API methods JobRadar uses: sendMessage, getMe and getUpdates. Ported from v1's
 * HttpTelegramClient. The bot token is part of every URL, so no request URI is ever logged.
 */
public class TelegramApi implements TelegramBot {

    private static final Logger log = LoggerFactory.getLogger(TelegramApi.class);

    /** One text message from a private chat, as getUpdates or the webhook deliver it. */
    public record IncomingMessage(long updateId, long chatId, String text) {}

    public record Updates(long nextOffset, List<IncomingMessage> messages) {}

    private final ChannelHttp http;
    private final JsonMapper json;
    private final NotificationSettings.Telegram settings;
    private volatile String username;

    public TelegramApi(ChannelHttp http, JsonMapper json, NotificationSettings.Telegram settings) {
        this.http = http;
        this.json = json;
        this.settings = settings;
        this.username = settings.botUsername();
    }

    @Override
    public boolean configured() {
        return settings.configured();
    }

    @Override
    public Optional<String> username() {
        if (username == null && configured()) {
            try {
                JsonNode me = call("getMe", Map.of(), ChannelHttp.REQUEST_TIMEOUT);
                username = me.path("result").path("username").asString(null);
            } catch (ChannelException e) {
                log.warn("Telegram getMe failed: {}", e.getMessage());
            }
        }
        return Optional.ofNullable(username);
    }

    @Override
    public void reply(long chatId, String text) {
        try {
            sendMessage(chatId, text, null);
        } catch (ChannelException e) {
            log.warn("Telegram reply to a binding chat failed: {}", e.getMessage());
        }
    }

    /** @param buttonUrl an "Open in JobRadar" button, or null for none */
    public void sendMessage(long chatId, String text, URI buttonUrl) throws ChannelException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", chatId);
        body.put("text", text);
        body.put("link_preview_options", Map.of("is_disabled", true));
        if (buttonUrl != null) {
            body.put("reply_markup", Map.of("inline_keyboard",
                    List.of(List.of(Map.of("text", "Open in JobRadar", "url", buttonUrl.toString())))));
        }
        call("sendMessage", body, ChannelHttp.REQUEST_TIMEOUT);
    }

    /** Long polling; only messages are asked for, and only text messages are returned. */
    public Updates getUpdates(long offset, int timeoutSeconds) throws ChannelException {
        Map<String, Object> body = Map.of("offset", offset, "timeout", timeoutSeconds,
                "allowed_updates", List.of("message"));
        JsonNode result = call("getUpdates", body, Duration.ofSeconds(timeoutSeconds + 10L)).path("result");
        long next = offset;
        List<IncomingMessage> messages = new ArrayList<>();
        for (JsonNode update : result) {
            long updateId = update.path("update_id").asLong();
            next = Math.max(next, updateId + 1);
            parse(update).ifPresent(messages::add);
        }
        return new Updates(next, messages);
    }

    /** Reads one Update object (getUpdates element or webhook body); empty when it is not a text message. */
    public Optional<IncomingMessage> parse(JsonNode update) {
        JsonNode message = update.path("message");
        if (message.isMissingNode() || !message.path("text").isString() || !message.path("chat").has("id")) {
            return Optional.empty();
        }
        return Optional.of(new IncomingMessage(update.path("update_id").asLong(),
                message.path("chat").path("id").asLong(), message.path("text").asString()));
    }

    private JsonNode call(String method, Map<String, Object> body, Duration timeout) throws ChannelException {
        if (!configured()) {
            throw ChannelException.permanent("Telegram is not configured");
        }
        String base = settings.apiUrl().toString().replaceAll("/+$", "");
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/bot" + settings.botToken() + "/" + method))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> response = http.send(request, "Telegram");
        if (!ChannelHttp.ok(response)) {
            throw failure(method, response.statusCode());
        }
        return json.readTree(response.body());
    }

    /** 403 means the user blocked the bot or left the chat: that subscription will never work again. */
    static ChannelException failure(String method, int status) {
        if (status == 403) {
            return ChannelException.subscriptionGone("Telegram " + method + " answered 403: the bot was blocked");
        }
        return ChannelException.fromHttpStatus("Telegram " + method, status);
    }
}
