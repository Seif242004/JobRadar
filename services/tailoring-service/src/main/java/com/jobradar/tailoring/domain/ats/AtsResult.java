package com.jobradar.tailoring.domain.ats;

import java.util.List;

/**
 * How well one CV text covers one posting.
 *
 * @param score            0 to 100: 85% keyword coverage, 15% section presence
 * @param keywordCoverage  weighted share of the posting's keywords found in the CV, 0 to 100
 * @param matched          keywords the CV contains, in order of importance
 * @param missing          keywords it lacks, in order of importance (skills first)
 * @param sectionsMissing  standard parts a parser looks for and did not find ("Skills", "Contact e-mail")
 */
public record AtsResult(double score, double keywordCoverage, List<String> matched, List<String> missing,
        List<String> sectionsMissing) {

    public AtsResult {
        matched = List.copyOf(matched);
        missing = List.copyOf(missing);
        sectionsMissing = List.copyOf(sectionsMissing);
    }
}
