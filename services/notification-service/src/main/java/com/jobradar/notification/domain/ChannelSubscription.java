package com.jobradar.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.net.URI;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One place a user receives notifications: an ntfy topic, a Telegram chat, an email address or a
 * browser's Web Push subscription. The factories validate the target, so an invalid row can never be
 * stored.
 */
@Entity
@Table(name = "channel_subscription")
public class ChannelSubscription {

    /** ntfy topic names: letters, digits, '-' and '_'; a long random one is the only secret. */
    private static final Pattern NTFY_TOPIC = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s.]+(?:\\.[^@\\s.]+)+");
    private static final Pattern TELEGRAM_CHAT = Pattern.compile("-?\\d{1,20}");

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChannelKind kind;

    /** Topic, chat id, address or push endpoint, depending on the kind. */
    @Column(nullable = false)
    private String target;

    /** Web Push only: the browser's P-256 public key (base64url, 65 bytes uncompressed). */
    private String p256dh;

    /** Web Push only: the browser's 16-byte authentication secret (base64url). */
    @Column(name = "auth_secret")
    private String authSecret;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "disabled_reason")
    private String disabledReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected ChannelSubscription() {}

    public static ChannelSubscription ntfy(UUID id, UUID userId, String topic, boolean enabled, Instant now) {
        return create(id, userId, ChannelKind.NTFY, validTopic(topic), null, null, enabled, now);
    }

    public static ChannelSubscription email(UUID id, UUID userId, String address, boolean enabled, Instant now) {
        return create(id, userId, ChannelKind.EMAIL, validEmail(address), null, null, enabled, now);
    }

    public static ChannelSubscription telegram(UUID id, UUID userId, long chatId, Instant now) {
        return create(id, userId, ChannelKind.TELEGRAM, Long.toString(chatId), null, null, true, now);
    }

    public static ChannelSubscription webPush(UUID id, UUID userId, String endpoint, String p256dh, String authSecret,
            boolean enabled, Instant now) {
        URI uri = validEndpoint(endpoint);
        requireKeyLength(p256dh, 65, "p256dh");
        requireKeyLength(authSecret, 16, "auth");
        return create(id, userId, ChannelKind.WEB_PUSH, uri.toString(), p256dh.strip(), authSecret.strip(), enabled, now);
    }

    private static ChannelSubscription create(UUID id, UUID userId, ChannelKind kind, String target, String p256dh,
            String authSecret, boolean enabled, Instant now) {
        ChannelSubscription s = new ChannelSubscription();
        s.id = id;
        s.userId = userId;
        s.kind = kind;
        s.target = target;
        s.p256dh = p256dh;
        s.authSecret = authSecret;
        s.enabled = enabled;
        s.createdAt = now;
        s.updatedAt = now;
        return s;
    }

    public void setEnabled(boolean value, Instant now) {
        this.enabled = value;
        if (value) {
            this.disabledReason = null;
        }
        this.updatedAt = now;
    }

    /** Only an ntfy topic can be renamed in place; other targets are proven by a binding or a browser. */
    public void retarget(String newTarget, Instant now) {
        if (newTarget == null || newTarget.strip().equals(target)) {
            return;
        }
        if (kind != ChannelKind.NTFY) {
            throw new IllegalArgumentException("the target of a " + kind + " channel cannot be changed; add a new one");
        }
        this.target = validTopic(newTarget);
        this.updatedAt = now;
    }

    /** What the settings page shows: the push service's host instead of a long, secret endpoint URL. */
    public String displayTarget() {
        return kind == ChannelKind.WEB_PUSH ? URI.create(target).getHost() : target;
    }

    static String validTopic(String topic) {
        String value = topic == null ? "" : topic.strip();
        if (!NTFY_TOPIC.matcher(value).matches()) {
            throw new IllegalArgumentException("an ntfy topic is 1 to 64 letters, digits, '-' or '_'");
        }
        return value;
    }

    static String validEmail(String address) {
        String value = address == null ? "" : address.strip().toLowerCase(Locale.ROOT);
        if (value.length() > 254 || !EMAIL.matcher(value).matches()) {
            throw new IllegalArgumentException("not an email address: " + address);
        }
        return value;
    }

    public static boolean isTelegramChatId(String value) {
        return value != null && TELEGRAM_CHAT.matcher(value).matches();
    }

    private static URI validEndpoint(String endpoint) {
        URI uri;
        try {
            uri = URI.create(endpoint == null ? "" : endpoint.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("the push endpoint is not a URL");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("the push endpoint must be an https URL");
        }
        return uri;
    }

    private static void requireKeyLength(String base64url, int bytes, String name) {
        byte[] decoded;
        try {
            decoded = Base64.getUrlDecoder().decode(base64url == null ? "" : base64url.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + " is not base64url");
        }
        if (decoded.length != bytes) {
            throw new IllegalArgumentException(name + " must be " + bytes + " bytes");
        }
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public ChannelKind kind() {
        return kind;
    }

    public String target() {
        return target;
    }

    public String p256dh() {
        return p256dh;
    }

    public String authSecret() {
        return authSecret;
    }

    public boolean enabled() {
        return enabled;
    }

    public String disabledReason() {
        return disabledReason;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
