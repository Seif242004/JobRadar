package com.jobradar.ingestion.application;

import com.jobradar.ingestion.domain.SourceDefinition;
import java.util.List;

/** The sources declared in configuration ({@code jobradar.ingestion.sources}), upserted at startup. */
public record SeedSources(List<SourceDefinition> sources) {

    public SeedSources {
        sources = List.copyOf(sources);
    }
}
