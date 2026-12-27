package com.jobradar.matching.application.port;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.matching.application.MatchRecord;
import com.jobradar.matching.domain.BandWindow;
import com.jobradar.matching.domain.PostingBrief;
import com.jobradar.matching.domain.PostingFacets;
import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

    /** Every visible match with its posting's outline (no description), for filters that do not read the text. */
    List<StoredMatch> outlines(UUID userId);

    /** How many visible matches have each facet value, for the filter chips. */
    FacetCounts facetCounts(UUID userId);

    /**
     * A short text that changes whenever anything the lists and counts show for this user changes: a match
     * scored, removed, hidden or saved, or its posting updated or closed. One small row from the database.
     */
    String stamp(UUID userId);

    /** Counts of eligible, open, not hidden matches per current band, today's new hot ones, saved and hidden. */
    Counts counts(UUID userId, BandWindow window, Instant startOfDay);

    /** Every match the user can see (eligible, open, not hidden) with the text the rules read. */
    List<StoredMatch> visible(UUID userId);

    /**
     * What earlier scoring left for this posting, by user: the matches that were eligible or that the user
     * acted on. A user who is not in the map has nothing to update when the posting does not suit them.
     */
    Map<UUID, Previous> previousByUser(UUID postingId);

    /** The same for one user, by posting. */
    Map<UUID, Previous> previousByPosting(UUID userId);

    /** Removes a match the user never acted on. */
    void delete(UUID userId, UUID postingId);

    /**
     * Takes matches off the lists once their posting's deadline has passed or it is older than the user's
     * age limit, in the database: those the user never acted on are removed, the others kept as ineligible.
     *
     * @return how many
     */
    int expire(Instant now);

    /**
     * Saved, open postings whose deadline falls between now and {@code until}, each given out once ever, so
     * the user is reminded once.
     */
    List<SavedClosing> claimSavedClosing(Instant now, Instant until);

    void setFeedback(UUID userId, UUID postingId, FeedbackKind kind);

    /** Takes back the user's last action on a match (an unsave). The feedback log keeps it. */
    void clearFeedback(UUID userId, UUID postingId);

    void deleteUser(UUID userId);

    /**
     * A match with its posting, and the posting's facets and brief (read from its text when not stored).
     * Lists and details leave the posting's description out: it is long and nothing they show needs it.
     */
    record StoredMatch(MatchRecord match, PostingSnapshot posting, PostingFacets facets, String brief) {

        public StoredMatch(MatchRecord match, PostingSnapshot posting) {
            this(match, posting, PostingFacets.of(posting), PostingBrief.of(posting.description()));
        }
    }

    /**
     * The last verdict on a (user, posting), as far as the next one needs it.
     *
     * @param rated the user acted on the match (saved, hid, applied, skipped)
     */
    record Previous(boolean eligible, String band, Double fitScore, Double llmFit, String llmReason, boolean rated) {}

    /** Value to count, per facet, most common first. */
    record FacetCounts(Map<String, Long> countries, Map<String, Long> kinds, Map<String, Long> seniorities,
            Map<String, Long> fields, Map<String, Long> remote, Map<String, Long> companies, long forStudents,
            long withSalary, long total) {}

    /** Keyset position: the last row of the previous page. */
    record Position(double key, UUID postingId) {

        /** Where a row stands in a list of this order: the number the list is sorted by, highest first. */
        public static Position of(StoredMatch row, MatchSort sort) {
            double key = switch (sort) {
                case BEST -> row.match().rankKey();
                case NEWEST -> micros(row.posting().reference());
                case CLOSING -> -micros(row.posting().deadline());
            };
            return new Position(key, row.match().postingId());
        }

        /** Whole microseconds, as the database keeps them: exact in a double until the year 2255. */
        private static double micros(Instant at) {
            return ChronoUnit.MICROS.between(Instant.EPOCH, at);
        }
    }

    /** A saved posting whose deadline is near. */
    record SavedClosing(UUID userId, UUID postingId, Instant deadline) {}

    record Counts(Map<Band, Long> perBand, Map<FitLevel, Long> perFit, long newHotToday, long total, long saved,
            long hidden) {}
}
