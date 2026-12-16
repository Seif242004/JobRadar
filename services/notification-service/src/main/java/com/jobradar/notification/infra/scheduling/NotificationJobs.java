package com.jobradar.notification.infra.scheduling;

import com.jobradar.notification.application.DeliveryDispatcher;
import com.jobradar.notification.application.DigestService;
import com.jobradar.notification.application.MatchAlertService;
import com.jobradar.notification.application.TelegramBindingService;
import com.jobradar.notification.application.WarmBatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The time-driven half of the service. Every job is safe on several instances at once: deliveries,
 * rechecks and warm batches are claimed with atomic updates, and a digest day is reserved by its
 * primary key. {@code jobradar.notification.jobs.enabled=false} turns them off (tests, a read-only replica).
 */
@Component
@ConditionalOnBooleanProperty(name = "jobradar.notification.jobs.enabled", matchIfMissing = true)
public class NotificationJobs {

    private static final Logger log = LoggerFactory.getLogger(NotificationJobs.class);

    private final DeliveryDispatcher dispatcher;
    private final MatchAlertService matchAlerts;
    private final WarmBatchService warmBatches;
    private final DigestService digests;
    private final TelegramBindingService telegram;

    public NotificationJobs(DeliveryDispatcher dispatcher, MatchAlertService matchAlerts, WarmBatchService warmBatches,
            DigestService digests, TelegramBindingService telegram) {
        this.dispatcher = dispatcher;
        this.matchAlerts = matchAlerts;
        this.warmBatches = warmBatches;
        this.digests = digests;
        this.telegram = telegram;
    }

    /** Retries, sends held by quiet hours, and anything the after-commit dispatch never started. */
    @Scheduled(fixedDelayString = "${jobradar.notification.jobs.dispatch-every:15s}", initialDelayString = "10s")
    public void dispatchDue() {
        int sent = dispatcher.dispatchDue();
        if (sent > 0) {
            log.debug("Dispatched {} due deliveries", sent);
        }
    }

    /** Strong hot matches whose wait for the tailored CV is over. */
    @Scheduled(fixedDelayString = "${jobradar.notification.jobs.recheck-every:30s}", initialDelayString = "15s")
    public void recheckWaitingMatches() {
        matchAlerts.recheckDue();
    }

    /** Warm batches at 00:00, 03:00, ... UTC. */
    @Scheduled(cron = "${jobradar.notification.jobs.warm-batch-cron:0 0 */3 * * *}", zone = "UTC")
    public void warmBatches() {
        log.info("Warm batch run: {} user(s) notified", warmBatches.run());
    }

    /** Checks every few minutes whose local digest time has come; each user's time zone differs. */
    @Scheduled(cron = "${jobradar.notification.jobs.digest-cron:0 */5 * * * *}", zone = "UTC")
    public void digests() {
        int ran = digests.runDue();
        if (ran > 0) {
            log.info("Digest run: {} user(s)", ran);
        }
    }

    @Scheduled(cron = "0 17 * * * *", zone = "UTC")
    public void purgeTelegramBindings() {
        telegram.purgeOld();
    }
}
