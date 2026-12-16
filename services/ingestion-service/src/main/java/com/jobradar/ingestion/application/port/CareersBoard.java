package com.jobradar.ingestion.application.port;

/**
 * A company's job board found behind a careers page.
 *
 * @param sourceType the connector type that reads it ({@code greenhouse}, {@code workable-board}…)
 * @param boardToken the company's token on that ATS, as the connector expects it
 */
public record CareersBoard(String sourceType, String boardToken) {}
