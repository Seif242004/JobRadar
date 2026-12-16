package com.jobradar.tailoring.domain.ats;

import com.jobradar.tailoring.domain.text.Tokens;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The keywords an ATS would look for in a CV for this posting. Taken from the posting alone, never
 * from the profile, so terms the candidate lacks lower the score instead of disappearing from it.
 *
 * <p>In order of importance, capped at {@link #MAX_KEYWORDS}:
 * <ol>
 *   <li>every dictionary skill the title or description mentions, even once (a named technology is
 *       the strongest signal a posting gives);</li>
 *   <li>the words of the title (v1's rule);</li>
 *   <li>noun phrases: two adjacent non-stopwords that occur at least twice ("distributed systems");</li>
 *   <li>words that occur at least twice in the description (v1's rule), most frequent first.</li>
 * </ol>
 * Words that are spellings of a skill are not repeated as terms.
 */
public record PostingKeywords(List<Keyword> keywords) {

    public static final int MAX_KEYWORDS = 30;

    public PostingKeywords {
        keywords = List.copyOf(keywords);
    }

    public static PostingKeywords extract(String title, String description, SkillDictionary skills) {
        String safeTitle = title == null ? "" : title;
        String safeDescription = description == null ? "" : description;
        Map<String, Keyword> result = new LinkedHashMap<>();

        for (SkillDictionary.Skill skill : skills.findIn(safeTitle + "\n" + safeDescription)) {
            add(result, Keyword.skill(skill));
        }
        for (String token : Tokens.of(safeTitle)) {
            if (!skills.isSkillToken(token)) {
                add(result, Keyword.words(Keyword.Kind.TITLE_TERM, List.of(token)));
            }
        }

        List<List<String>> runs = new ArrayList<>(Tokens.runs(safeTitle));
        runs.addAll(Tokens.runs(safeDescription));
        Set<String> phraseWords = new LinkedHashSet<>();
        for (Map.Entry<List<String>, Integer> phrase : sortedByCount(bigrams(runs, skills))) {
            if (phrase.getValue() >= 2) {
                add(result, Keyword.words(Keyword.Kind.PHRASE, phrase.getKey()));
                phraseWords.addAll(phrase.getKey());
            }
        }

        Map<List<String>, Integer> counts = new HashMap<>();
        for (String token : Tokens.of(safeDescription)) {
            counts.merge(List.of(token), 1, Integer::sum);
        }
        for (Map.Entry<List<String>, Integer> term : sortedByCount(counts)) {
            String token = term.getKey().getFirst();
            if (term.getValue() >= 2 && !skills.isSkillToken(token) && !phraseWords.contains(token)) {
                add(result, Keyword.words(Keyword.Kind.TERM, term.getKey()));
            }
        }
        return new PostingKeywords(new ArrayList<>(result.values()));
    }

    public boolean isEmpty() {
        return keywords.isEmpty();
    }

    public int totalWeight() {
        return keywords.stream().mapToInt(k -> k.kind().weight()).sum();
    }

    /** The keywords' display texts, in order of importance. */
    public List<String> texts() {
        return keywords.stream().map(Keyword::text).toList();
    }

    private static void add(Map<String, Keyword> result, Keyword keyword) {
        if (result.size() < MAX_KEYWORDS) {
            result.putIfAbsent(keyword.text().toLowerCase(java.util.Locale.ROOT), keyword);
        }
    }

    /** Adjacent word pairs; a pair that is (part of) a skill name is already covered by the skill. */
    private static Map<List<String>, Integer> bigrams(List<List<String>> runs, SkillDictionary skills) {
        Map<List<String>, Integer> counts = new HashMap<>();
        for (List<String> run : runs) {
            for (int i = 0; i + 1 < run.size(); i++) {
                String first = run.get(i);
                String second = run.get(i + 1);
                if (!skills.isSkillToken(first) && !skills.isSkillToken(second)
                        && !skills.isSkillToken(first + " " + second)) {
                    counts.merge(List.of(first, second), 1, Integer::sum);
                }
            }
        }
        return counts;
    }

    /** Most frequent first; ties alphabetically, so the result is deterministic. */
    private static List<Map.Entry<List<String>, Integer>> sortedByCount(Map<List<String>, Integer> counts) {
        return counts.entrySet().stream()
                .sorted(Map.Entry.<List<String>, Integer>comparingByValue().reversed()
                        .thenComparing(e -> String.join(" ", e.getKey())))
                .toList();
    }
}
