package com.jobradar.matching.domain;

import java.util.regex.Pattern;

/** What a title says about rank. A word is not enough: a "Staff Accountant" is a beginner, a "Staff Engineer" is not. */
final class TitleRank {

    /** Words of rank that say nothing about rank here. */
    private static final Pattern NO_RANK = Pattern.compile(
            "\\bstaff (accountant|auditor|nurse)|\\blead[- ]?gen\\w*|\\bleads? (qualification|research)|\\bhead ?office"
                    + "|\\boffice of the \\w+");

    /** A beginner's title, whatever it is an assistant or an intern to: "Junior Account Manager", "Product Manager Intern". */
    private static final Pattern BEGINNER = Pattern.compile(
            "\\b(junior|jr)\\b|^\\W*(interns?|trainee|fresh)\\b|\\b(interns?|internship|trainee)\\s*($|[^\\p{L}\\s])");

    private static final Pattern SENIOR = Pattern.compile("\\b(senior|sr)\\b");

    /** The first step of a job family: "Tax Associate", "Controls Engineer I", "L1 Support". */
    private static final Pattern FIRST_STEP = Pattern.compile(
            "\\bassociate\\b(?!,? (director|partner|vice|manager|professor|general|principal|lead|head))"
                    + "|\\b(engineer|analyst|developer|accountant|specialist|technician|agent|consultant) (i|1)\\b"
                    + "|\\b(l1|level (1|one)|tier (1|one))\\b|\\bcadet\\b|مبتدئ");

    private TitleRank() {}

    /** The title without the words that only look like a rank. */
    static String plain(String lowerTitle) {
        return NO_RANK.matcher(lowerTitle).replaceAll(" ");
    }

    static boolean beginner(String lowerTitle) {
        return BEGINNER.matcher(lowerTitle).find() && !SENIOR.matcher(lowerTitle).find();
    }

    static boolean firstStep(String lowerTitle) {
        return FIRST_STEP.matcher(lowerTitle).find();
    }
}
