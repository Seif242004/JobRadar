package com.jobradar.application.infra.scheduling;

import com.jobradar.application.application.MaintenanceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the housekeeping on a fixed delay. Every step is an idempotent bulk statement, so two replicas
 * running it at the same time do no harm and need no leader election.
 */
@Component
@ConditionalOnBooleanProperty(name = "jobradar.applications.maintenance.enabled", matchIfMissing = true)
public class MaintenanceJob {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceJob.class);

    private final MaintenanceService maintenance;

    public MaintenanceJob(MaintenanceService maintenance) {
        this.maintenance = maintenance;
    }

    @Scheduled(initialDelayString = "${jobradar.applications.maintenance.initial-delay:PT30S}",
            fixedDelayString = "${jobradar.applications.maintenance.interval:PT5M}")
    public void run() {
        try {
            maintenance.run();
        } catch (RuntimeException e) {
            // A failed run must not kill the schedule; the next run retries everything.
            log.error("Maintenance run failed", e);
        }
    }
}
