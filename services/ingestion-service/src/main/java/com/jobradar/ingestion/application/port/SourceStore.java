package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.domain.SourceDefinition;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The {@code source} table and the run lease that keeps one run at a time per source. */
public interface SourceStore {

    List<SourceDefinition> findAll();

    Optional<SourceDefinition> findByKey(String key);

    /** Inserts or updates a configured source; its run history and back-off are kept. */
    void upsert(SourceDefinition source);

    /**
     * Takes the source's run lease until {@code leaseUntil} and stamps {@code last_run_at = now}, in
     * one conditional update. False when another run (on any replica) holds an unexpired lease. A
     * crashed run's lease simply expires.
     */
    boolean tryAcquireLease(String key, Instant now, Instant leaseUntil);

    void releaseLease(String key);

    void blockUntil(String key, Instant until);

    /**
     * Switches a source off (or back on) from the Sources page. A paused source is read back with
     * {@code enabled = false}, so the scheduler skips it; configuration's own flag is untouched.
     */
    void setPaused(String key, boolean paused);

    /** Keys of the sources an admin paused. */
    Set<String> pausedKeys();
}
