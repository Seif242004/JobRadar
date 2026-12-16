package com.jobradar.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/**
 * How and when one user wants to be told. Created with defaults when the account is registered (or
 * lazily on first use, since an event or a request can beat {@code user.registered}).
 */
@Entity
@Table(name = "notification_preference")
public class NotificationPreference {

    public static final String DEFAULT_TIMEZONE = "Africa/Cairo";
    public static final int DEFAULT_DAILY_PUSH_CAP = 10;
    public static final int DEFAULT_APPLY_NOW_MIN_FIT = 85;
    public static final LocalTime DEFAULT_DIGEST_TIME = LocalTime.of(8, 0);
    public static final int MAX_DAILY_PUSH_CAP = 100;
    public static final int MIN_APPLY_NOW_FIT = 50;

    @Id
    @Column(name = "user_id")
    private UUID userId;

    private String email;

    @Column(nullable = false)
    private String timezone;

    @Column(name = "quiet_start")
    private LocalTime quietStart;

    @Column(name = "quiet_end")
    private LocalTime quietEnd;

    @Column(name = "daily_push_cap", nullable = false)
    private int dailyPushCap;

    @Column(name = "digest_enabled", nullable = false)
    private boolean digestEnabled;

    @Column(name = "digest_time", nullable = false)
    private LocalTime digestTime;

    @Column(name = "apply_now_min_fit", nullable = false)
    private int applyNowMinFit;

    @Column(name = "ntfy_enabled", nullable = false)
    private boolean ntfyEnabled;

    @Column(name = "telegram_enabled", nullable = false)
    private boolean telegramEnabled;

    @Column(name = "email_enabled", nullable = false)
    private boolean emailEnabled;

    @Column(name = "web_push_enabled", nullable = false)
    private boolean webPushEnabled;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected NotificationPreference() {}

    public static NotificationPreference defaults(UUID userId, String email, Instant now) {
        NotificationPreference p = new NotificationPreference();
        p.userId = userId;
        p.email = blankToNull(email);
        p.timezone = DEFAULT_TIMEZONE;
        p.dailyPushCap = DEFAULT_DAILY_PUSH_CAP;
        p.digestEnabled = true;
        p.digestTime = DEFAULT_DIGEST_TIME;
        p.applyNowMinFit = DEFAULT_APPLY_NOW_MIN_FIT;
        p.ntfyEnabled = true;
        p.telegramEnabled = true;
        p.emailEnabled = true;
        p.webPushEnabled = true;
        p.createdAt = now;
        p.updatedAt = now;
        return p;
    }

    /** Applies a partial update; validates everything before changing anything. */
    public void apply(PreferenceChanges changes, Instant now) {
        if (changes.timezone() != null) {
            parseZone(changes.timezone());
        }
        if (changes.applyNowMinFit() != null
                && (changes.applyNowMinFit() < MIN_APPLY_NOW_FIT || changes.applyNowMinFit() > 100)) {
            throw new IllegalArgumentException("applyNowMinFit must be between " + MIN_APPLY_NOW_FIT + " and 100");
        }
        if (changes.dailyPushCap() != null
                && (changes.dailyPushCap() < 0 || changes.dailyPushCap() > MAX_DAILY_PUSH_CAP)) {
            throw new IllegalArgumentException("dailyPushCap must be between 0 and " + MAX_DAILY_PUSH_CAP);
        }
        if (changes.quietHours() != null) {
            this.quietStart = changes.quietHours().map(QuietHours::start).orElse(null);
            this.quietEnd = changes.quietHours().map(QuietHours::end).orElse(null);
        }
        if (changes.timezone() != null) {
            this.timezone = parseZone(changes.timezone()).getId();
        }
        if (changes.applyNowMinFit() != null) {
            this.applyNowMinFit = changes.applyNowMinFit();
        }
        if (changes.dailyPushCap() != null) {
            this.dailyPushCap = changes.dailyPushCap();
        }
        if (changes.digestEnabled() != null) {
            this.digestEnabled = changes.digestEnabled();
        }
        if (changes.digestTime() != null) {
            this.digestTime = changes.digestTime();
        }
        if (changes.channels() != null) {
            changes.channels().forEach((channel, enabled) -> {
                if (enabled != null) {
                    setChannelEnabled(channel, enabled);
                }
            });
        }
        this.updatedAt = now;
    }

    /** Remembers the account email when the registration event arrives after a lazy creation. */
    public boolean fillEmail(String accountEmail, Instant now) {
        if (email == null && blankToNull(accountEmail) != null) {
            this.email = accountEmail.strip();
            this.updatedAt = now;
            return true;
        }
        return false;
    }

    public boolean channelEnabled(ChannelKind channel) {
        return switch (channel) {
            case NTFY -> ntfyEnabled;
            case TELEGRAM -> telegramEnabled;
            case EMAIL -> emailEnabled;
            case WEB_PUSH -> webPushEnabled;
        };
    }

    private void setChannelEnabled(ChannelKind channel, boolean enabled) {
        switch (channel) {
            case NTFY -> ntfyEnabled = enabled;
            case TELEGRAM -> telegramEnabled = enabled;
            case EMAIL -> emailEnabled = enabled;
            case WEB_PUSH -> webPushEnabled = enabled;
        }
    }

    public Optional<QuietHours> quietHours() {
        return quietStart == null || quietEnd == null ? Optional.empty() : Optional.of(new QuietHours(quietStart, quietEnd));
    }

    public ZoneId zone() {
        return parseZone(timezone);
    }

    private static ZoneId parseZone(String id) {
        try {
            return ZoneId.of(id.strip());
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("unknown time zone: " + id);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public UUID userId() {
        return userId;
    }

    public String email() {
        return email;
    }

    public String timezone() {
        return timezone;
    }

    public int dailyPushCap() {
        return dailyPushCap;
    }

    public boolean digestEnabled() {
        return digestEnabled;
    }

    public LocalTime digestTime() {
        return digestTime;
    }

    public int applyNowMinFit() {
        return applyNowMinFit;
    }
}
