package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

/**
 * Writes the configured sources into the {@code source} table at startup. Configuration owns a
 * source's type, settings, schedule, rate limit and enabled flag (so each environment can switch
 * sources on and off); the database owns its run history and back-off.
 */
public class SourceSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SourceSeeder.class);

    private final SeedSources seed;
    private final SourceStore sources;

    public SourceSeeder(SeedSources seed, SourceStore sources) {
        this.seed = seed;
        this.sources = sources;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (SourceDefinition source : seed.sources()) {
            SourceSchedule.parse(source.schedule()); // fail fast on a typo instead of at the first tick
            sources.upsert(source);
        }
        log.info("Seeded {} sources ({} enabled)", seed.sources().size(),
                seed.sources().stream().filter(SourceDefinition::enabled).count());
    }
}
