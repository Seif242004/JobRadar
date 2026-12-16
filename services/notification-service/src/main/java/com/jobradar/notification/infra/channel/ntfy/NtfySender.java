package com.jobradar.notification.infra.channel.ntfy;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.application.port.ChannelSender;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.infra.channel.ChannelHttp;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * ntfy (ntfy.sh or a self-hosted server): JSON publish to the server root with the user's topic. The topic
 * name is the only secret on the public server, so users pick long random ones; a self-hosted server
 * can require an access token (NTFY_TOKEN). Ported from v1's NtfyClient, minus the tap callbacks.
 */
public class NtfySender implements ChannelSender {

    private final ChannelHttp http;
    private final JsonMapper json;
    private final URI serverUrl;
    private final String token;

    public NtfySender(ChannelHttp http, JsonMapper json, NotificationSettings.Ntfy settings) {
        this.http = http;
        this.json = json;
        this.serverUrl = settings.url();
        this.token = settings.token();
    }

    @Override
    public ChannelKind kind() {
        return ChannelKind.NTFY;
    }

    @Override
    public boolean configured() {
        return true;
    }

    @Override
    public void send(OutboundMessage message, Destination destination) throws ChannelException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("topic", destination.target());
        body.put("title", message.title());
        body.put("message", message.bodyOrTitle());
        // 5 = "max": breaks through the phone's do-not-disturb on Android; only apply-now earns it.
        body.put("priority", message.urgent() ? 5 : 3);
        body.put("tags", List.of(message.urgent() ? "rotating_light" : "briefcase"));
        body.put("click", message.url().toString());
        body.put("actions", List.of(Map.of("action", "view", "label", "Open", "url", message.url().toString())));
        HttpRequest.Builder request = HttpRequest.newBuilder(serverUrl)
                .timeout(ChannelHttp.REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        HttpResponse<String> response = http.send(request.build(), "ntfy");
        if (!ChannelHttp.ok(response)) {
            throw ChannelException.fromHttpStatus("ntfy", response.statusCode());
        }
    }
}
