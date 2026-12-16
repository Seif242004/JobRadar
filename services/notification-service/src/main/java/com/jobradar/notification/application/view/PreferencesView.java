package com.jobradar.notification.application.view;

import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.NotificationPreference;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Map;

/** Notification preferences; times are local "HH:mm" in {@code timezone}. */
public record PreferencesView(QuietHoursView quietHours, String timezone, int applyNowMinFit, int dailyPushCap,
        boolean digestEnabled, String digestTime, Map<ChannelKind, Boolean> channels, String email) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record QuietHoursView(String start, String end) {}

    public static PreferencesView of(NotificationPreference p) {
        Map<ChannelKind, Boolean> channels = new EnumMap<>(ChannelKind.class);
        for (ChannelKind kind : ChannelKind.values()) {
            channels.put(kind, p.channelEnabled(kind));
        }
        QuietHoursView quiet = p.quietHours()
                .map(q -> new QuietHoursView(HH_MM.format(q.start()), HH_MM.format(q.end())))
                .orElse(null);
        return new PreferencesView(quiet, p.timezone(), p.applyNowMinFit(), p.dailyPushCap(), p.digestEnabled(),
                HH_MM.format(p.digestTime()), channels, p.email());
    }
}
