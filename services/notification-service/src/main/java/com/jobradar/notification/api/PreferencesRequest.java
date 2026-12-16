package com.jobradar.notification.api;

import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.PreferenceChanges;
import com.jobradar.notification.domain.QuietHours;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;

/**
 * PUT /notifications/preferences. The web app sends quiet hours, time zone and the apply-now threshold;
 * the other fields are optional and kept when absent. Quiet hours follow PUT semantics: absent or null
 * switches them off.
 */
record PreferencesRequest(
        @Valid QuietHoursRequest quietHours,
        @Size(max = 64) String timezone,
        @Min(50) @Max(100) Integer applyNowMinFit,
        @Min(0) @Max(100) Integer dailyPushCap,
        Boolean digestEnabled,
        @Pattern(regexp = HH_MM, message = "use HH:mm") String digestTime,
        Map<ChannelKind, Boolean> channels) {

    static final String HH_MM = "([01]\\d|2[0-3]):[0-5]\\d";

    record QuietHoursRequest(
            @NotNull @Pattern(regexp = HH_MM, message = "use HH:mm") String start,
            @NotNull @Pattern(regexp = HH_MM, message = "use HH:mm") String end) {}

    PreferenceChanges toChanges() {
        Optional<QuietHours> quiet = Optional.ofNullable(quietHours)
                .map(q -> new QuietHours(LocalTime.parse(q.start()), LocalTime.parse(q.end())));
        return new PreferenceChanges(quiet, timezone, applyNowMinFit, dailyPushCap, digestEnabled,
                digestTime == null ? null : LocalTime.parse(digestTime), channels);
    }
}
