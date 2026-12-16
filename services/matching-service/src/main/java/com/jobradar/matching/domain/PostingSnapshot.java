package com.jobradar.matching.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * The posting fields matching needs, as stored in {@code posting_embedding}.
 *
 * @param remotePolicy      ONSITE, HYBRID, REMOTE or UNKNOWN (null when the source gave none)
 * @param level             ingestion's level, for example INTERN or JUNIOR; null when unknown
 * @param jobType           ingestion's job type, for example FULL_TIME or INTERNSHIP; null when unknown
 * @param description       the start of the description (see {@link #MAX_TEXT_CHARS})
 * @param descriptionLength length of the full description, a ranker feature
 * @param trustScore        ingestion's 0 to 1 trust score; null when it has not scored the posting
 */
public record PostingSnapshot(
        UUID id,
        String title,
        String companyName,
        String location,
        String remotePolicy,
        String level,
        String jobType,
        String description,
        int descriptionLength,
        String source,
        Double trustScore,
        Instant deadline,
        Instant postedAt,
        Instant firstSeenAt,
        Instant closedAt) {

    /** Posting text sent to the models is cut here; the top of a posting carries the signal. */
    public static final int MAX_TEXT_CHARS = 3000;

    public boolean closed() {
        return closedAt != null;
    }

    public Instant reference() {
        return Bands.reference(postedAt, firstSeenAt);
    }

    public Duration age(Instant now) {
        return Bands.age(postedAt, firstSeenAt, now);
    }

    /** What is embedded and what the reranker reads: title, company, then the description, truncated. */
    public String modelText() {
        StringBuilder text = new StringBuilder(title == null ? "" : title);
        if (companyName != null && !companyName.isBlank()) {
            text.append('\n').append(companyName);
        }
        if (description != null && !description.isBlank()) {
            text.append('\n').append(description);
        }
        return truncate(text.toString());
    }

    public static String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= MAX_TEXT_CHARS ? text : text.substring(0, MAX_TEXT_CHARS);
    }
}
