package com.jobradar.ingestion.domain;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import java.time.Instant;

/**
 * One posting as a connector read it, before normalisation, dedupe and scoring.
 *
 * @param source       connector type, for example {@code greenhouse}; with {@code externalId} the idempotency key
 * @param externalId   the posting's ID inside that source (board-prefixed where IDs are only unique per board)
 * @param companyName  employer name as the source spells it; may be null
 * @param title        job title
 * @param location     free-text location; may be null
 * @param remotePolicy what the source states, or null when it states nothing (inferred later from the text)
 * @param description  plain-text description; may be null (alert e-mails carry none)
 * @param channelHint  how the source says one applies ({@code ATS} for a board's own form, {@code WEB} for a job
 *                     board page); the detector may refine it from the text
 * @param applyUrl     URL (or e-mail address) to apply at; may be null
 * @param deadline     closing time when the posting states one
 * @param postedAt     publication time, only when the source gives a trustworthy one
 * @param jobTypeHint  employment type text from the source (for example {@code Full Time}); may be null
 */
public record RawPosting(
        String source,
        String externalId,
        String companyName,
        String title,
        String location,
        RemotePolicy remotePolicy,
        String description,
        ApplyChannel channelHint,
        String applyUrl,
        Instant deadline,
        Instant postedAt,
        String jobTypeHint) {

    /** The same posting with another description (used when a richer text was found). */
    public RawPosting withDescription(String newDescription) {
        return new RawPosting(source, externalId, companyName, title, location, remotePolicy, newDescription,
                channelHint, applyUrl, deadline, postedAt, jobTypeHint);
    }
}
