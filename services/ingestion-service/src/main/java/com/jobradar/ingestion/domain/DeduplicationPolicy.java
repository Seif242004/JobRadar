package com.jobradar.ingestion.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Cross-source dedupe. The same job often reaches us twice: from a company's Greenhouse board and
 * from a LinkedIn alert, or from Workable search and the Workable board. A posting from another
 * source is the same job when
 * <ul>
 *   <li>its canonical apply URL is the same (an e-mail address is never compared: one HR mailbox
 *       receives many different jobs), or</li>
 *   <li>its normalised company + title + location hash is the same and the earlier one was first
 *       seen within the window (14 days by default). Companies re-post the same title for a new
 *       opening months later, so an old match is a new job.</li>
 * </ul>
 * The catalog keeps the earliest sighting as the canonical posting, so the posting's age never
 * resets because a second source found it later.
 */
public final class DeduplicationPolicy {

    private final Duration contentWindow;

    public DeduplicationPolicy(Duration contentWindow) {
        this.contentWindow = contentWindow;
    }

    public Duration contentWindow() {
        return contentWindow;
    }

    /** The canonical posting {@code incoming} duplicates, if any: the earliest-seen match. */
    public Optional<Posting> findDuplicate(PreparedPosting incoming, List<Posting> candidates, Instant now) {
        String url = PostingNormalizer.isHttpUrl(incoming.apply().applyUrl()) ? incoming.apply().applyUrl() : null;
        String sourceUrl = PostingNormalizer.isHttpUrl(incoming.apply().sourceUrl()) ? incoming.apply().sourceUrl() : null;
        Instant windowStart = now.minus(contentWindow);
        return candidates.stream()
                .filter(c -> !(c.source().equals(incoming.source()) && c.externalId().equals(incoming.externalId())))
                .filter(c -> sameUrl(c, url, sourceUrl)
                        || (c.contentHash().equals(incoming.contentHash()) && !c.firstSeenAt().isBefore(windowStart)))
                .min(Comparator.comparing(Posting::firstSeenAt).thenComparing(Posting::id));
    }

    private static boolean sameUrl(Posting candidate, String url, String sourceUrl) {
        if (url == null && sourceUrl == null) {
            return false;
        }
        return (url != null && (url.equals(candidate.applyUrl()) || url.equals(candidate.sourceUrl())))
                || (sourceUrl != null && (sourceUrl.equals(candidate.applyUrl()) || sourceUrl.equals(candidate.sourceUrl())));
    }

    /**
     * The canonical posting enriched with what the duplicate knows and it does not: a missing (or much
     * shorter) description, location, deadline, apply e-mail or company, and the earlier publication
     * time. It counts as seen now. Trust is re-scored by the caller when the description changed.
     */
    public Posting merge(Posting canonical, PreparedPosting duplicate, Instant now) {
        String description = canonical.description();
        if (duplicate.description() != null && (description == null || muchRicher(duplicate.description(), description))) {
            description = duplicate.description();
        }
        Instant postedAt = canonical.postedAt();
        if (duplicate.postedAt() != null && (postedAt == null || duplicate.postedAt().isBefore(postedAt))) {
            postedAt = duplicate.postedAt();
        }
        return new Posting(canonical.id(), canonical.source(), canonical.sourceKey(), canonical.externalId(),
                canonical.companyId(), firstNonNull(canonical.companyName(), duplicate.companyName()), canonical.title(),
                firstNonNull(canonical.location(), duplicate.location()), canonical.remotePolicy(), canonical.level(),
                canonical.jobType(), description, canonical.applyUrl(), canonical.applyChannel(),
                firstNonNull(canonical.applyEmail(), duplicate.apply().applyEmail()), canonical.sourceUrl(),
                canonical.contentHash(), postedAt, canonical.firstSeenAt(), now, canonical.closedAt(),
                canonical.closeReason(), canonical.missedRuns(), firstNonNull(canonical.deadline(), duplicate.deadline()),
                canonical.trust(), canonical.submittedBy());
    }

    /** A description is worth taking over when it is at least half as long again and not trivially so. */
    private static boolean muchRicher(String candidate, String current) {
        return candidate.length() >= current.length() * 1.5 && candidate.length() - current.length() >= 200;
    }

    private static <T> T firstNonNull(T first, T second) {
        return first != null ? first : second;
    }
}
