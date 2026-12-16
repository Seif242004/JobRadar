package com.jobradar.notification.domain;

import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;

/**
 * A partial update of the notification preferences. A null field keeps the stored value, so a client
 * that knows only some of the settings (the web app sends quiet hours, time zone and the apply-now
 * threshold) cannot reset the others by accident. {@code quietHours} is tri-state: null keeps,
 * an empty optional clears, a value replaces.
 */
public record PreferenceChanges(
        Optional<QuietHours> quietHours,
        String timezone,
        Integer applyNowMinFit,
        Integer dailyPushCap,
        Boolean digestEnabled,
        LocalTime digestTime,
        Map<ChannelKind, Boolean> channels) {

    public static PreferenceChanges none() {
        return new PreferenceChanges(null, null, null, null, null, null, null);
    }
}
