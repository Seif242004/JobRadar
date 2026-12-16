package com.jobradar.ingestion.domain;

import com.jobradar.contracts.events.ApplyChannel;

/**
 * Where and how to apply.
 *
 * @param channel    EMAIL, WEB, GOOGLE_FORM, ATS or UNKNOWN
 * @param applyUrl   the URL to apply at (canonical form); null for e-mail-only postings
 * @param applyEmail the address to send the application to, when the posting names one
 * @param sourceUrl  the page the posting was read from, kept when the apply URL was replaced by a form
 */
public record ApplyTarget(ApplyChannel channel, String applyUrl, String applyEmail, String sourceUrl) {}
