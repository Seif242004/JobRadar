package com.jobradar.matching.application.port;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.domain.FitLevel;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What a match list is narrowed to. Every list is optional: an empty list means "any". Within one
 * list the values are alternatives (internship OR working student); across lists they all apply.
 *
 * @param band         one band, decided with the band window; null for all
 * @param fit          one fit level (top, good or possible match), decided by the fit score; null for all
 * @param trackId      one of the user's tracks; null for all
 * @param text         words that must all appear in the title, company, place or description, case ignored; null
 *                     for none
 * @param countries    country names as {@code PostingFacets.country} writes them, such as "Egypt"
 * @param remote       remote policies: REMOTE, HYBRID, ONSITE
 * @param includeRemoteAnywhere with {@code countries}, also keep remote postings that name no country
 * @param kinds        FULL_TIME, PART_TIME, INTERNSHIP, WORKING_STUDENT, GRADUATE_PROGRAM, CONTRACT
 * @param seniorities  STUDENT, ENTRY, JUNIOR, MID, SENIOR, LEAD, UNKNOWN
 * @param fields       SOFTWARE, DATA_AI, INFRA, SECURITY, QA, DESIGN, PRODUCT, FINANCE, MECHATRONICS, BUSINESS, OTHER
 * @param company      part of the company name, case ignored; null for any
 * @param postedSince  only postings dated on or after this instant; null for any age
 * @param forStudents  only postings open to students
 * @param withSalary   only postings that publish their pay
 * @param saved        only postings the user saved
 * @param hidden       only postings the user hid, so one can be put back
 * @param sort         the order of the list; null for {@link MatchSort#BEST}
 */
public record MatchFilters(Band band, FitLevel fit, UUID trackId, String text, List<String> countries, List<String> remote,
        boolean includeRemoteAnywhere, List<String> kinds, List<String> seniorities, List<String> fields,
        String company, Instant postedSince, boolean forStudents, boolean withSalary, boolean saved,
        boolean hidden, MatchSort sort) {

    public MatchFilters {
        countries = countries == null ? List.of() : List.copyOf(countries);
        remote = remote == null ? List.of() : List.copyOf(remote);
        kinds = kinds == null ? List.of() : List.copyOf(kinds);
        seniorities = seniorities == null ? List.of() : List.copyOf(seniorities);
        fields = fields == null ? List.of() : List.copyOf(fields);
        sort = sort == null ? MatchSort.BEST : sort;
        text = blankToNull(text);
        company = blankToNull(company);
    }

    /** Only a band and a track, as the list took before the filters. */
    public static MatchFilters of(Band band, UUID trackId) {
        return new MatchFilters(band, null, trackId, null, List.of(), List.of(), false, List.of(), List.of(), List.of(),
                null, null, false, false, false, false, null);
    }

    /** Every match dated on or after this instant, as the radar shows them. */
    public static MatchFilters postedSince(Instant since) {
        return new MatchFilters(null, null, null, null, List.of(), List.of(), false, List.of(), List.of(), List.of(),
                null, since, false, false, false, false, null);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
