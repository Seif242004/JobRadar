package com.jobradar.notification.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Decides which external channels a new notification goes to, and when. In-app delivery is not
 * planned here: it always happens. The rules, in order:
 *
 * <ol>
 *   <li>only enabled subscriptions whose channel the kind may use and the user has not switched off;
 *   <li>alerts beyond the user's daily push cap stay in the app (the digest is exempt);
 *   <li>during quiet hours the pushes are queued until the window ends, never dropped.
 * </ol>
 */
public final class DeliveryPlanner {

    /** Why a notification did not go out to channels right away. */
    public enum Hold { NONE, QUIET_HOURS, DAILY_CAP, NO_CHANNELS }

    public record PlannedDelivery(UUID subscriptionId, ChannelKind channel, Instant notBefore) {}

    public record Plan(List<PlannedDelivery> deliveries, Hold hold) {

        public Plan {
            deliveries = List.copyOf(deliveries);
        }

        /** True when the notification uses one of the day's pushes. */
        public boolean pushed() {
            return !deliveries.isEmpty();
        }
    }

    private DeliveryPlanner() {}

    /**
     * @param pushesToday pushes of cap-counting kinds the user already got since local midnight
     */
    public static Plan plan(NotificationKind kind, NotificationPreference preferences,
            List<ChannelSubscription> subscriptions, long pushesToday, Instant now) {
        List<ChannelSubscription> usable = subscriptions.stream()
                .filter(ChannelSubscription::enabled)
                .filter(s -> kind.mayUse(s.kind()))
                .filter(s -> preferences.channelEnabled(s.kind()))
                .toList();
        if (usable.isEmpty()) {
            return new Plan(List.of(), Hold.NO_CHANNELS);
        }
        if (kind.countsTowardCap() && pushesToday >= preferences.dailyPushCap()) {
            return new Plan(List.of(), Hold.DAILY_CAP);
        }
        Instant quietEnd = preferences.quietHours()
                .flatMap(q -> q.endOfWindowContaining(now, preferences.zone()))
                .orElse(null);
        Instant notBefore = quietEnd == null ? now : quietEnd;
        List<PlannedDelivery> deliveries = usable.stream()
                .map(s -> new PlannedDelivery(s.id(), s.kind(), notBefore))
                .toList();
        return new Plan(deliveries, quietEnd == null ? Hold.NONE : Hold.QUIET_HOURS);
    }

    /** Local midnight in the user's zone: the daily cap resets there, not at UTC midnight. */
    public static Instant startOfDay(Instant now, ZoneId zone) {
        LocalDate today = now.atZone(zone).toLocalDate();
        return today.atStartOfDay(zone).toInstant();
    }
}
