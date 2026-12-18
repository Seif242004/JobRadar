package com.jobradar.matching.application.port;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.matching.application.MatchRecord;
import com.jobradar.matching.domain.BandWindow;
import com.jobradar.matching.domain.PostingFacets;
import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** {@code match}: verdicts per (user, posting). */
public interface MatchStore {

    void upsert(MatchRecord match);

    Optional<StoredMatch> find(UUID userId, UUID postingId);

    /**
     * Eligible matches of open, not hidden postings, in priority order (rank key desc, posting id desc).
     *
     * @param filters what to narrow to; bands are decided with {@code window}
     * @param after   continue after this position, or null for the first page
     */
    List<StoredMatch> list(UUID userId, MatchFilters filters, BandWindow window, Position after, int limit);

    /** How many visible matches have each facet value, for the filter chips. */
    FacetCounts facetCounts(UUID userId);

    /** Counts of eligible, open, not hidden matches per current band, and today's new hot ones. */
    Counts counts(UUID userId, BandWindow window, Instant startOfDay);

    /** Every match the user can see (eligible, open, not hidden), for re-checking under newer rules. */
    List<StoredMatch> visible(UUID userId);

    void setFeedback(UUID userId, UUID postingId, FeedbackKind kind);

    /** Takes back the user's last action on a match (an unsave). The feedback log keeps it. */
    void clearFeedback(UUID userId, UUID postingId);

    void deleteUser(UUID userId);

    /** A match with the posting it is about. */
    /** A match with its posting and the posting's facets (read from the posting when not stored). */
    record StoredMatch(MatchRecord match, PostingSnapshot posting, PostingFacets facets) {

        public StoredMatch(MatchRecord match, PostingSnapshot posting) {
            this(match, posting, PostingFacets.of(posting));
        }
    }

    /** Value to count, per facet, most common first. */
    record FacetCounts(Map<String, Long> countries, Map<String, Long> kinds, Map<String, Long> seniorities,
            Map<String, Long> fields, Map<String, Long> remote, Map<String, Long> companies, long forStudents,
            long withSalary, long total) {}

    /** Keyset position: the last row of the previous page. */
    record Position(double rankKey, UUID postingId) {}

    record Counts(Map<Band, Long> perBand, Map<FitLevel, Long> perFit, long newHotToday) {}
}
