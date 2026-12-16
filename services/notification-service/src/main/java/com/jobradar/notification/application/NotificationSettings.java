package com.jobradar.notification.application;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Tunables of the notification service, under {@code jobradar.notification}. Secrets (bot token,
 * VAPID private key, ntfy token) come from the environment and have no default.
 *
 * @param frontendUrl     public URL of the web app; every link in a push is made absolute with it
 * @param applyNowMaxAge  a posting older than this no longer gets an apply-now push
 * @param cvWaitWindow    how long a strong hot match waits for its tailored CV before a plain push
 * @param ingestionUrl    ingestion-service, for posting titles in message texts
 */
@ConfigurationProperties("jobradar.notification")
public record NotificationSettings(
        URI frontendUrl,
        Duration applyNowMaxAge,
        Duration cvWaitWindow,
        URI ingestionUrl,
        Delivery delivery,
        Sse sse,
        Ntfy ntfy,
        Telegram telegram,
        Email email,
        WebPush webPush) {

    public NotificationSettings {
        frontendUrl = frontendUrl == null ? URI.create("http://localhost:5173") : frontendUrl;
        applyNowMaxAge = applyNowMaxAge == null ? Duration.ofMinutes(60) : applyNowMaxAge;
        cvWaitWindow = cvWaitWindow == null ? Duration.ofMinutes(15) : cvWaitWindow;
        ingestionUrl = ingestionUrl == null ? URI.create("http://localhost:8083") : ingestionUrl;
        delivery = delivery == null ? new Delivery(0, null, 0, null, null, 0) : delivery;
        sse = sse == null ? new Sse(null, null, 0) : sse;
        ntfy = ntfy == null ? new Ntfy(null, null) : ntfy;
        telegram = telegram == null ? new Telegram(null, null, null, false, null, null) : telegram;
        email = email == null ? new Email(null) : email;
        webPush = webPush == null ? new WebPush(null, null, null, null, null) : webPush;
    }

    public static NotificationSettings defaults() {
        return new NotificationSettings(null, null, null, null, null, null, null, null, null, null);
    }

    /** {@code https://app.example} + {@code /postings/1} → an absolute link for a channel message. */
    public URI absolute(String path) {
        String base = frontendUrl.toString().replaceAll("/+$", "");
        return URI.create(base + (path == null ? "/" : path));
    }

    /**
     * @param maxAttempts tries per delivery before it is marked FAILED
     * @param lease       how long a claimed delivery stays claimed if its dispatcher dies mid-send
     */
    public record Delivery(int maxAttempts, Duration firstRetry, double retryFactor, Duration maxRetry, Duration lease,
            int batchSize) {
        public Delivery {
            maxAttempts = maxAttempts <= 0 ? 5 : maxAttempts;
            firstRetry = firstRetry == null ? Duration.ofSeconds(30) : firstRetry;
            retryFactor = retryFactor < 1 ? 4 : retryFactor;
            maxRetry = maxRetry == null ? Duration.ofHours(1) : maxRetry;
            lease = lease == null ? Duration.ofMinutes(2) : lease;
            batchSize = batchSize <= 0 ? 100 : batchSize;
        }
    }

    /** @param maxStreamsPerUser tabs one user may keep open; the oldest stream is closed beyond it */
    public record Sse(Duration heartbeat, Duration timeout, int maxStreamsPerUser) {
        public Sse {
            heartbeat = heartbeat == null ? Duration.ofSeconds(25) : heartbeat;
            timeout = timeout == null ? Duration.ofMinutes(30) : timeout;
            maxStreamsPerUser = maxStreamsPerUser <= 0 ? 5 : maxStreamsPerUser;
        }
    }

    /** @param token optional access token for a self-hosted ntfy server that requires auth */
    public record Ntfy(URI url, String token) {
        public Ntfy {
            url = url == null ? URI.create("https://ntfy.sh") : url;
            token = blankToNull(token);
        }
    }

    /**
     * @param botToken       from TELEGRAM_BOT_TOKEN; Telegram is off without it
     * @param botUsername    optional; looked up with getMe when absent
     * @param pollingEnabled run the getUpdates loop that completes chat bindings (one instance only);
     *                       leave it off when Telegram calls the webhook instead
     * @param webhookSecret  TELEGRAM_WEBHOOK_SECRET; Telegram echoes it in a header, so only Telegram can
     *                       post updates. The webhook is refused while it is unset.
     */
    public record Telegram(String botToken, String botUsername, URI apiUrl, boolean pollingEnabled, Duration bindingTtl,
            String webhookSecret) {
        public Telegram {
            botToken = blankToNull(botToken);
            botUsername = blankToNull(botUsername);
            webhookSecret = blankToNull(webhookSecret);
            apiUrl = apiUrl == null ? URI.create("https://api.telegram.org") : apiUrl;
            bindingTtl = bindingTtl == null ? Duration.ofMinutes(15) : bindingTtl;
        }

        public boolean configured() {
            return botToken != null;
        }
    }

    public record Email(String from) {
        public Email {
            from = from == null || from.isBlank() ? "JobRadar <notifications@jobradar.local>" : from;
        }
    }

    /**
     * @param publicKey    VAPID public key, base64url of the 65-byte uncompressed P-256 point
     * @param privateKey   VAPID private key, base64url of the 32-byte scalar
     * @param subject      contact for push services, a {@code mailto:} or {@code https:} URI
     * @param allowedHosts push service hosts (or parent domains) a subscription endpoint may point to;
     *                     anything else is refused, so the service cannot be made to POST to arbitrary URLs
     */
    public record WebPush(String publicKey, String privateKey, String subject, List<String> allowedHosts, Duration ttl) {
        public WebPush {
            publicKey = blankToNull(publicKey);
            privateKey = blankToNull(privateKey);
            subject = subject == null || subject.isBlank() ? "mailto:notifications@jobradar.local" : subject;
            allowedHosts = allowedHosts == null || allowedHosts.isEmpty()
                    ? List.of("fcm.googleapis.com", "updates.push.services.mozilla.com", "push.services.mozilla.com",
                            "notify.windows.com", "push.apple.com")
                    : List.copyOf(allowedHosts);
            ttl = ttl == null ? Duration.ofHours(24) : ttl;
        }

        public boolean configured() {
            return publicKey != null && privateKey != null;
        }

        public boolean allows(String host) {
            if (host == null) {
                return false;
            }
            String h = host.toLowerCase(java.util.Locale.ROOT);
            return allowedHosts.stream().map(a -> a.toLowerCase(java.util.Locale.ROOT))
                    .anyMatch(a -> h.equals(a) || h.endsWith("." + a));
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
