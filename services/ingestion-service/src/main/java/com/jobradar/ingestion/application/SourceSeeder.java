package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;

/**
 * Writes the configured sources into the {@code source} table at startup. Configuration owns a
 * source's type, settings, schedule, rate limit and enabled flag (so each environment can switch
 * sources on and off); the database owns its run history and back-off.
 *
 * <p>It runs while the context starts, before any scheduled task does. As an {@code ApplicationRunner} it ran
 * beside the scheduler, whose first look then missed a release's new sources: that hour's refresh found nothing
 * due and ended, and the jobs those sources brought in were matched an hour late.
 */
public class SourceSeeder implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(SourceSeeder.class);

    private final SeedSources seed;
    private final SourceStore sources;

    public SourceSeeder(SeedSources seed, SourceStore sources) {
        this.seed = seed;
        this.sources = sources;
    }

    @Override
    public void afterSingletonsInstantiated() {
        for (SourceDefinition source : seed.sources()) {
            SourceSchedule.parse(source.schedule()); // fail fast on a typo instead of at the first tick
            sources.upsert(source);
        }
        log.info("Seeded {} sources ({} enabled)", seed.sources().size(),
                seed.sources().stream().filter(SourceDefinition::enabled).count());
    }
}
