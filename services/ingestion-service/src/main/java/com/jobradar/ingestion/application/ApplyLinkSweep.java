package com.jobradar.ingestion.application;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link ApplyLinkChecker} on its own schedule, next to the dispatcher. Each batch runs on its own
 * virtual thread, because a batch waits on slow pages and per-host rate limits and must never hold up
 * the scheduler thread that starts due sources. A sweep that finds the last batch still going skips.
 */
public class ApplyLinkSweep {

    private static final Logger log = LoggerFactory.getLogger(ApplyLinkSweep.class);

    private final ApplyLinkChecker checker;
    private final AtomicBoolean running = new AtomicBoolean();

    public ApplyLinkSweep(ApplyLinkChecker checker) {
        this.checker = checker;
    }

    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "${jobradar.ingestion.link-check.every:PT15M}")
    public void sweep() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().name("apply-link-check").start(() -> {
            try {
                checker.checkBatch();
            } catch (RuntimeException e) {
                log.warn("Apply-link check failed: {}", e.getMessage());
            } finally {
                running.set(false);
            }
        });
    }
}
