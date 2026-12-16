package com.jobradar.ingestion.application;

import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.SourceHealth;
import com.jobradar.ingestion.domain.SourceRun;

/**
 * A source as {@code GET /sources} shows it.
 *
 * @param configured false when its connector lacks a credential (for example Gmail without a refresh token)
 * @param lastRun    its latest run, or null when it never ran
 * @param paused     switched off by an admin on the Sources page
 * @param health     how it is doing, derived from the above
 */
public record SourceView(SourceDefinition source, boolean configured, SourceRun lastRun, boolean paused,
        SourceHealth health) {}
