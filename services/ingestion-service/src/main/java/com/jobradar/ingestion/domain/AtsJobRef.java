package com.jobradar.ingestion.domain;

/**
 * One job on an ATS board, read from its public URL, so a pasted link can be fetched through the
 * ATS's API instead of scraping the page.
 *
 * @param atsType    greenhouse, lever, ashby or workable
 * @param boardToken the board token
 * @param jobId      the job's ID (Workable: its shortcode)
 */
public record AtsJobRef(String atsType, String boardToken, String jobId) {}
