package com.jobradar.tailoring.domain.ats;

import com.jobradar.tailoring.domain.text.Tokens;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Keyword ATS score (ported from v1's {@code AtsScorer} and {@code AtsChecker}): how much of what a
 * posting asks for a CV's text contains, plus whether the standard sections a parser looks for are
 * there. Deterministic, free, and explainable line by line in the report. Nothing here changes a CV.
 */
public final class AtsScorer {

    static final double KEYWORD_SHARE = 0.85;
    static final double SECTION_SHARE = 0.15;

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");

    /** Headings a parser maps to its fields; any of the alternatives counts. */
    private static final List<SectionCheck> SECTIONS = List.of(
            new SectionCheck("Experience or Projects", List.of("experience", "projects")),
            new SectionCheck("Education", List.of("education")),
            new SectionCheck("Skills", List.of("skills")));

    private record SectionCheck(String name, List<String> headings) {}

    private final SkillDictionary skills;

    public AtsScorer(SkillDictionary skills) {
        this.skills = skills;
    }

    public PostingKeywords keywords(String title, String description) {
        return PostingKeywords.extract(title, description, skills);
    }

    public AtsResult score(PostingKeywords keywords, String cvText) {
        String text = cvText == null ? "" : cvText;
        Set<SkillDictionary.Skill> cvSkills = new HashSet<>(skills.findIn(text));
        Set<String> cvTokens = new HashSet<>(Tokens.of(text));
        Set<List<String>> cvPairs = pairs(text);

        List<Keyword> matched = new ArrayList<>();
        List<Keyword> missing = new ArrayList<>();
        int matchedWeight = 0;
        for (Keyword keyword : keywords.keywords()) {
            boolean found = switch (keyword.kind()) {
                case SKILL -> cvSkills.contains(keyword.skill());
                case PHRASE -> cvPairs.contains(keyword.tokens());
                case TITLE_TERM, TERM -> cvTokens.containsAll(keyword.tokens());
            };
            if (found) {
                matched.add(keyword);
                matchedWeight += keyword.kind().weight();
            } else {
                missing.add(keyword);
            }
        }
        double coverage = keywords.isEmpty() ? 0.0 : matchedWeight * 100.0 / keywords.totalWeight();

        List<String> sectionsMissing = sectionsMissing(text);
        double sections = (SECTIONS.size() + 1 - sectionsMissing.size()) * 100.0 / (SECTIONS.size() + 1);
        double score = round1(KEYWORD_SHARE * coverage + SECTION_SHARE * sections);

        // Only named skills are reported as missing: those are what a reader can act on (by surfacing a
        // bullet that already says it). Title words, phrases and repeated words still count toward the
        // score, but listed on their own they read as noise ("graduated", "coalition technologies").
        List<String> missingTexts = missing.stream()
                .filter(k -> k.kind() == Keyword.Kind.SKILL)
                .map(Keyword::text)
                .toList();
        return new AtsResult(score, round1(coverage), matched.stream().map(Keyword::text).toList(), missingTexts,
                sectionsMissing);
    }

    private static List<String> sectionsMissing(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> missing = new ArrayList<>();
        for (SectionCheck check : SECTIONS) {
            if (check.headings().stream().noneMatch(h -> Pattern.compile("(?m)^\\s*" + h + "\\s*$").matcher(lower).find())) {
                missing.add(check.name());
            }
        }
        if (!EMAIL.matcher(text).find()) {
            missing.add("Contact e-mail");
        }
        return missing;
    }

    private static Set<List<String>> pairs(String text) {
        Set<List<String>> pairs = new HashSet<>();
        for (List<String> run : Tokens.runs(text)) {
            for (int i = 0; i + 1 < run.size(); i++) {
                pairs.add(List.of(run.get(i), run.get(i + 1)));
            }
        }
        return pairs;
    }

    static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
