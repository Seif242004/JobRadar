package com.jobradar.notification.infra.channel.webpush;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.application.port.ChannelSender;
import com.jobradar.notification.application.port.WebPushKeys;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.infra.channel.ChannelHttp;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Browser notifications through the browser vendor's push service (RFC 8030), with an encrypted payload
 * (RFC 8291) and VAPID authentication (RFC 8292). The service worker receives
 * {@code {"title","body","url","kind","id"}} and shows it. Off when VAPID keys are not configured.
 */
public class WebPushSender implements ChannelSender, WebPushKeys {

    private final ChannelHttp http;
    private final JsonMapper json;
    private final NotificationSettings.WebPush settings;
    private final VapidSigner vapid;
    private final Aes128Gcm encryption;

    /** @param vapid null when VAPID_PUBLIC_KEY / VAPID_PRIVATE_KEY are not set */
    public WebPushSender(ChannelHttp http, JsonMapper json, NotificationSettings.WebPush settings, VapidSigner vapid,
            Aes128Gcm encryption) {
        this.http = http;
        this.json = json;
        this.settings = settings;
        this.vapid = vapid;
        this.encryption = encryption;
    }

    @Override
    public ChannelKind kind() {
        return ChannelKind.WEB_PUSH;
    }

    @Override
    public boolean configured() {
        return vapid != null;
    }

    @Override
    public Optional<String> publicKey() {
        return vapid == null ? Optional.empty() : Optional.of(vapid.publicKey());
    }

    @Override
    public void send(OutboundMessage message, Destination destination) throws ChannelException {
        if (vapid == null) {
            throw ChannelException.permanent("Web Push is not configured");
        }
        URI endpoint = URI.create(destination.target());
        if (!settings.allows(endpoint.getHost())) {
            throw ChannelException.subscriptionGone("push endpoint host is not an allowed push service");
        }
        byte[] payload;
        try {
            payload = encryption.encrypt(payload(message), P256.base64url(destination.p256dh()),
                    P256.base64url(destination.authSecret()));
        } catch (IllegalArgumentException e) {
            // A malformed browser key can never work; the subscription is switched off.
            throw ChannelException.subscriptionGone("the browser's push keys are invalid: " + e.getMessage());
        }
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(ChannelHttp.REQUEST_TIMEOUT)
                .header("Authorization", vapid.authorization(endpoint))
                .header("Content-Encoding", "aes128gcm")
                .header("Content-Type", "application/octet-stream")
                .header("TTL", Long.toString(settings.ttl().toSeconds()))
                .header("Urgency", message.urgent() ? "high" : "normal")
                .POST(HttpRequest.BodyPublishers.ofByteArray(payload))
                .build();
        HttpResponse<String> response = http.send(request, "Web Push");
        if (!ChannelHttp.ok(response)) {
            // 404 and 410 mean the user unsubscribed or the browser dropped the subscription.
            throw ChannelException.fromHttpStatus("Web Push", response.statusCode());
        }
    }

    private byte[] payload(OutboundMessage message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", message.title());
        body.put("body", message.body());
        body.put("url", message.url().toString());
        body.put("kind", message.kind().name());
        body.put("id", message.notificationId() == null ? null : message.notificationId().toString());
        return json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
    }
}
