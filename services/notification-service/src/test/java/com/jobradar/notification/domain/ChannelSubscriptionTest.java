package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ChannelSubscriptionTest {

    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    static final UUID USER = UUID.randomUUID();
    static final String P256DH = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[65]);
    static final String AUTH = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]);

    @Test
    void ntfyTopicsAreChecked() {
        assertThat(ChannelSubscription.ntfy(UUID.randomUUID(), USER, " jobradar-7f3a_x ", true, NOW).target())
                .isEqualTo("jobradar-7f3a_x");
        assertThatThrownBy(() -> ChannelSubscription.ntfy(UUID.randomUUID(), USER, "has space", true, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChannelSubscription.ntfy(UUID.randomUUID(), USER, "../admin", true, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emailAddressesAreNormalised() {
        assertThat(ChannelSubscription.email(UUID.randomUUID(), USER, " Me@Example.COM ", false, NOW).target())
                .isEqualTo("me@example.com");
        assertThatThrownBy(() -> ChannelSubscription.email(UUID.randomUUID(), USER, "not-an-email", true, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void webPushNeedsAnHttpsEndpointAndTheBrowsersKeys() {
        ChannelSubscription s = ChannelSubscription.webPush(UUID.randomUUID(), USER,
                "https://fcm.googleapis.com/fcm/send/abc", P256DH, AUTH, true, NOW);
        assertThat(s.displayTarget()).isEqualTo("fcm.googleapis.com");

        assertThatThrownBy(() -> ChannelSubscription.webPush(UUID.randomUUID(), USER, "http://fcm.googleapis.com/x",
                P256DH, AUTH, true, NOW)).hasMessageContaining("https");
        assertThatThrownBy(() -> ChannelSubscription.webPush(UUID.randomUUID(), USER, "https://fcm.googleapis.com/x",
                AUTH, AUTH, true, NOW)).hasMessageContaining("p256dh");
    }

    @Test
    void onlyAnNtfyTopicCanBeRenamed() {
        ChannelSubscription ntfy = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "old-topic", true, NOW);
        ntfy.retarget("new-topic", NOW);
        assertThat(ntfy.target()).isEqualTo("new-topic");

        ChannelSubscription email = ChannelSubscription.email(UUID.randomUUID(), USER, "me@example.com", true, NOW);
        assertThatThrownBy(() -> email.retarget("other@example.com", NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reEnablingClearsTheReason() {
        ChannelSubscription s = ChannelSubscription.telegram(UUID.randomUUID(), USER, 42, NOW);
        s.setEnabled(false, NOW);
        assertThat(s.enabled()).isFalse();
        s.setEnabled(true, NOW);
        assertThat(s.enabled()).isTrue();
        assertThat(s.disabledReason()).isNull();
        assertThat(ChannelSubscription.isTelegramChatId("-100123")).isTrue();
        assertThat(ChannelSubscription.isTelegramChatId("abc")).isFalse();
    }

    @Test
    void emailCheckStaysQuickOnAddressesBuiltToSlowARegexDown() {
        String hostile = "a@" + "a.".repeat(120) + "@";
        assertTimeoutPreemptively(Duration.ofSeconds(1), () ->
                assertThatThrownBy(() -> ChannelSubscription.email(UUID.randomUUID(), USER, hostile, true, NOW))
                        .isInstanceOf(IllegalArgumentException.class));
        assertThat(ChannelSubscription.email(UUID.randomUUID(), USER, "Seif@Mail.Example.com", true, NOW).target())
                .isEqualTo("seif@mail.example.com");
        assertThatThrownBy(() -> ChannelSubscription.email(UUID.randomUUID(), USER, "seif@localhost", true, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
