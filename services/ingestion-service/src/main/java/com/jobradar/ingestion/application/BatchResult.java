package com.jobradar.ingestion.application;

/**
 * Totals of one batch of fetched postings.
 *
 * @param errors     postings that failed to store (each in its own transaction, so the others are kept)
 * @param firstError a short description of the first failure, for {@code source_run.error}
 */
public record BatchResult(int fetched, int created, int updated, int unchanged, int duplicates, int errors,
        String firstError) {}
