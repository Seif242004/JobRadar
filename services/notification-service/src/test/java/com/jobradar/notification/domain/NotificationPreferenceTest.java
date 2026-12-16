package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationPreferenceTest {

    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void defaultsAreCairoEightAmEightyFiveAndAllChannelsOn() {
        NotificationPreference p = NotificationPreference.defaults(UUID.randomUUID(), " me@example.com ", NOW);

        assertThat(p.timezone()).isEqualTo("Africa/Cairo");
        assertThat(p.digestTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(p.applyNowMinFit()).isEqualTo(85);
        assertThat(p.dailyPushCap()).isEqualTo(10);
        assertThat(p.quietHours()).isEmpty();
        assertThat(p.email()).isEqualTo("me@example.com");
        for (ChannelKind kind : ChannelKind.values()) {
            assertThat(p.channelEnabled(kind)).isTrue();
        }
    }

    @Test
    void aPartialUpdateKeepsTheRest() {
        NotificationPreference p = NotificationPreference.defaults(UUID.randomUUID(), null, NOW);
        p.apply(new PreferenceChanges(Optional.of(new QuietHours(LocalTime.of(22, 0), LocalTime.of(7, 0))),
                "Europe/Berlin", 90, null, null, null, Map.of(ChannelKind.EMAIL, false)), NOW);

        assertThat(p.timezone()).isEqualTo("Europe/Berlin");
        assertThat(p.applyNowMinFit()).isEqualTo(90);
        assertThat(p.dailyPushCap()).isEqualTo(10);
        assertThat(p.quietHours()).contains(new QuietHours(LocalTime.of(22, 0), LocalTime.of(7, 0)));
        assertThat(p.channelEnabled(ChannelKind.EMAIL)).isFalse();
        assertThat(p.channelEnabled(ChannelKind.NTFY)).isTrue();

        p.apply(new PreferenceChanges(Optional.empty(), null, null, null, null, null, null), NOW);
        assertThat(p.quietHours()).isEmpty();
        assertThat(p.timezone()).isEqualTo("Europe/Berlin");
    }

    @Test
    void anInvalidChangeChangesNothing() {
        NotificationPreference p = NotificationPreference.defaults(UUID.randomUUID(), null, NOW);

        assertThatThrownBy(() -> p.apply(new PreferenceChanges(null, "Mars/Olympus", 70, null, null, null, null), NOW))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("time zone");
        assertThatThrownBy(() -> p.apply(new PreferenceChanges(null, null, 40, null, null, null, null), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> p.apply(new PreferenceChanges(null, null, null, 101, null, null, null), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(p.applyNowMinFit()).isEqualTo(85);
        assertThat(p.timezone()).isEqualTo("Africa/Cairo");
    }

    @Test
    void theRegistrationEmailFillsAGapButNeverOverwrites() {
        NotificationPreference p = NotificationPreference.defaults(UUID.randomUUID(), null, NOW);
        assertThat(p.fillEmail("first@example.com", NOW)).isTrue();
        assertThat(p.fillEmail("second@example.com", NOW)).isFalse();
        assertThat(p.email()).isEqualTo("first@example.com");
    }
}
