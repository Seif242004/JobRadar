package com.jobradar.notification.infra.channel;

import com.jobradar.notification.application.ChannelException;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * The plain JDK client every channel shares. Deliberately not Spring's {@code RestClient.Builder}: that
 * one carries the starter's bearer-token interceptor, and a JobRadar token must never reach ntfy,
 * Telegram or a browser's push service.
 */
public final class ChannelHttp {

    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient client;

    public ChannelHttp(HttpClient client) {
        this.client = client;
    }

    public static ChannelHttp withDefaults() {
        return new ChannelHttp(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
    }

    /** Sends and returns the response; network errors and interrupts become transient failures. */
    public HttpResponse<String> send(HttpRequest request, String channel) throws ChannelException {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw ChannelException.transientFailure(channel + " is unreachable: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ChannelException.transientFailure(channel + " send was interrupted", e);
        }
    }

    public static boolean ok(HttpResponse<?> response) {
        return response.statusCode() / 100 == 2;
    }
}
