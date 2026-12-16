package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.notification.domain.DeliveryPlanner.Hold;
import com.jobradar.notification.domain.DeliveryPlanner.Plan;
import com.jobradar.notification.domain.DeliveryPlanner.PlannedDelivery;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeliveryPlannerTest {

    static final Instant NOON_CAIRO = Instant.parse("2026-12-16T10:00:00Z");
    static final Instant MIDNIGHT_CAIRO = Instant.parse("2026-12-16T22:00:00Z");
    static final UUID USER = UUID.randomUUID();

    final ChannelSubscription ntfy = ChannelSubscription.ntfy(UUID.randomUUID(), USER, "jobradar-7f3a", true, NOON_CAIRO);
    final ChannelSubscription email = ChannelSubscription.email(UUID.randomUUID(), USER, "me@example.com", true, NOON_CAIRO);
    final ChannelSubscription telegram = ChannelSubscription.telegram(UUID.randomUUID(), USER, 42L, NOON_CAIRO);

    @Test
    void anApplyNowGoesToEveryEnabledChannelAtOnce() {
        Plan plan = DeliveryPlanner.plan(NotificationKind.APPLY_NOW, prefs(), List.of(ntfy, email, telegram), 0,
                NOON_CAIRO);

        assertThat(plan.hold()).isEqualTo(Hold.NONE);
        assertThat(plan.deliveries()).extracting(PlannedDelivery::channel)
                .containsExactlyInAnyOrder(ChannelKind.NTFY, ChannelKind.EMAIL, ChannelKind.TELEGRAM);
        assertThat(plan.deliveries()).allSatisfy(d -> assertThat(d.notBefore()).isEqualTo(NOON_CAIRO));
    }

    @Test
    void aNormalMatchDoesNotGoToTheInbox() {
        Plan plan = DeliveryPlanner.plan(NotificationKind.MATCH, prefs(), List.of(ntfy, email), 0, NOON_CAIRO);

        assertThat(plan.deliveries()).extracting(PlannedDelivery::channel).containsExactly(ChannelKind.NTFY);
    }

    @Test
    void applicationLifecycleNewsStaysInTheApp() {
        for (NotificationKind kind : List.of(NotificationKind.PROPOSED, NotificationKind.SENT, NotificationKind.REPLY,
                NotificationKind.STATUS_CHANGED, NotificationKind.FOLLOW_UP)) {
            Plan plan = DeliveryPlanner.plan(kind, prefs(), List.of(ntfy, email, telegram), 0, NOON_CAIRO);
            assertThat(plan.deliveries()).as(kind.name()).isEmpty();
            assertThat(plan.hold()).isEqualTo(Hold.NO_CHANNELS);
        }
    }

    @Test
    void disabledSubscriptionsAndSwitchedOffChannelsAreLeftOut() {
        ntfy.setEnabled(false, NOON_CAIRO);
        NotificationPreference prefs = prefs();
        prefs.apply(new PreferenceChanges(null, null, null, null, null, null, Map.of(ChannelKind.TELEGRAM, false)),
                NOON_CAIRO);

        Plan plan = DeliveryPlanner.plan(NotificationKind.APPLY_NOW, prefs, List.of(ntfy, email, telegram), 0,
                NOON_CAIRO);

        assertThat(plan.deliveries()).extracting(PlannedDelivery::channel).containsExactly(ChannelKind.EMAIL);
    }

    @Test
    void theDailyCapKeepsFurtherAlertsInTheApp() {
        NotificationPreference prefs = prefs();
        prefs.apply(new PreferenceChanges(null, null, null, 3, null, null, null), NOON_CAIRO);

        assertThat(DeliveryPlanner.plan(NotificationKind.MATCH, prefs, List.of(ntfy), 2, NOON_CAIRO).pushed()).isTrue();
        Plan capped = DeliveryPlanner.plan(NotificationKind.MATCH, prefs, List.of(ntfy), 3, NOON_CAIRO);
        assertThat(capped.hold()).isEqualTo(Hold.DAILY_CAP);
        assertThat(capped.pushed()).isFalse();
    }

    @Test
    void theDigestIsExemptFromTheCap() {
        NotificationPreference prefs = prefs();
        prefs.apply(new PreferenceChanges(null, null, null, 0, null, null, null), NOON_CAIRO);

        assertThat(DeliveryPlanner.plan(NotificationKind.DIGEST, prefs, List.of(ntfy), 99, NOON_CAIRO).pushed())
                .isTrue();
    }

    @Test
    void quietHoursQueueThePushUntilMorning() {
        NotificationPreference prefs = prefs();
        prefs.apply(new PreferenceChanges(Optional.of(new QuietHours(LocalTime.of(23, 0), LocalTime.of(7, 30))),
                null, null, null, null, null, null), NOON_CAIRO);

        Plan plan = DeliveryPlanner.plan(NotificationKind.APPLY_NOW, prefs, List.of(ntfy), 0, MIDNIGHT_CAIRO);

        assertThat(plan.hold()).isEqualTo(Hold.QUIET_HOURS);
        assertThat(plan.deliveries()).singleElement()
                .satisfies(d -> assertThat(d.notBefore()).isEqualTo(Instant.parse("2026-12-17T05:30:00Z")));
    }

    @Test
    void theCapResetsAtLocalMidnight() {
        assertThat(DeliveryPlanner.startOfDay(Instant.parse("2026-12-16T21:59:00Z"), ZoneId.of("Africa/Cairo")))
                .isEqualTo(Instant.parse("2026-12-15T22:00:00Z"));
        assertThat(DeliveryPlanner.startOfDay(MIDNIGHT_CAIRO, ZoneId.of("Africa/Cairo")))
                .isEqualTo(Instant.parse("2026-12-16T22:00:00Z"));
    }

    static NotificationPreference prefs() {
        return NotificationPreference.defaults(USER, "me@example.com", NOON_CAIRO);
    }
}
