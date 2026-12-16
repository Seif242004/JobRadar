package com.jobradar.profile.domain.validation;

import com.jobradar.profile.domain.SuggestionFlag;
import com.jobradar.profile.domain.ValidationOutcome;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guards the user's CV against an LLM's creativity: compares a proposed text with the original bullet
 * and with everything else in the profile, and flags what the user never said.
 *
 * <ul>
 *   <li>{@link SuggestionFlag#NEW_SKILL}: a technology that appears nowhere in the profile. Candidates
 *       come from the curated {@link SkillDictionary} plus a heuristic for tech-looking tokens the
 *       dictionary does not know yet (CamelCase like "TypeScript", acronyms like "GCP", names like
 *       "Vue.js" or "C#", and capitalised words in the middle of a sentence such as "Kubernetes").</li>
 *   <li>{@link SuggestionFlag#NEW_NUMBER}: a number the original bullet does not contain. For a brand
 *       new bullet there is no original, so the whole profile is the reference.</li>
 *   <li>{@link SuggestionFlag#LONGER_THAN_LIMIT}: longer than {@code maxLength} characters.</li>
 * </ul>
 *
 * <p>The validator only flags; it is deliberately strict because a false alarm costs the user a glance,
 * while a missed invention could cost them an interview.
 */
public final class NoInventionValidator {

    public static final int DEFAULT_MAX_LENGTH = 220;

    private static final Pattern CAMEL_CASE = Pattern.compile("(?<![\\p{L}\\p{N}])(?:[A-Z][a-z]+[A-Z][A-Za-z0-9]*|[a-z]+[A-Z][A-Za-z0-9]*)(?![\\p{L}\\p{N}])");
    private static final Pattern ACRONYM = Pattern.compile("(?<![\\p{L}\\p{N}])[A-Z][A-Z0-9]{1,5}(?![\\p{L}\\p{N}])");
    private static final Pattern TECH_SYMBOL = Pattern.compile("(?<![\\p{L}\\p{N}])(?:[A-Za-z]+\\.(?:js|JS|NET|net|io)|\\.NET|[A-Za-z]\\+\\+|[A-Za-z]#)(?![\\p{L}\\p{N}])");
    private static final Pattern CAPITALIZED = Pattern.compile("(?<![\\p{L}\\p{N}'’])[A-Z][a-z]{2,}(?![\\p{L}\\p{N}])");

    /**
     * Capitalised or upper-case words that are ordinary English on a CV, not skills. Words at the start
     * of a sentence are skipped separately.
     */
    private static final Set<String> NOT_SKILLS = Set.of(
            "i", "a", "an", "the", "cv", "api", "apis", "ui", "ux", "id", "ids", "ok", "us", "usa", "uk", "eu",
            "ceo", "cto", "cfo", "hr", "pr", "qa", "kpi", "kpis", "roi", "b2b", "b2c", "mvp", "poc", "etc",
            "q1", "q2", "q3", "q4", "am", "pm", "gpa", "phd", "msc", "bsc", "ba", "ma",
            "january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
            "november", "december", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct",
            "nov", "dec", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
            "english", "arabic", "french", "german", "spanish", "team", "teams", "university", "company",
            "intern", "internship", "engineer", "engineering", "developer", "senior", "junior", "lead");

    private final SkillDictionary dictionary;
    private final int maxLength;

    public NoInventionValidator(SkillDictionary dictionary, int maxLength) {
        this.dictionary = dictionary;
        this.maxLength = maxLength;
    }

    /**
     * @param proposed the text the agent suggests
     * @param original the bullet's current text, or null when the suggestion is a new bullet
     * @param profile  the whole profile, original bullet included
     */
    public ValidationOutcome validate(String proposed, String original, ProfileCorpus profile) {
        Set<SuggestionFlag> flags = EnumSet.noneOf(SuggestionFlag.class);
        List<String> details = new ArrayList<>();

        List<String> newSkills = newSkills(proposed, profile);
        if (!newSkills.isEmpty()) {
            flags.add(SuggestionFlag.NEW_SKILL);
            details.add("NEW_SKILL: " + String.join(", ", newSkills));
        }

        List<String> newNumbers = newNumbers(proposed, original, profile);
        if (!newNumbers.isEmpty()) {
            flags.add(SuggestionFlag.NEW_NUMBER);
            details.add("NEW_NUMBER: " + String.join(", ", newNumbers));
        }

        int length = proposed.strip().length();
        if (length > maxLength) {
            flags.add(SuggestionFlag.LONGER_THAN_LIMIT);
            details.add("LONGER_THAN_LIMIT: " + length + " > " + maxLength + " characters");
        }
        return new ValidationOutcome(flags, details);
    }

    /** Skill-like terms of the proposed text that the profile never mentions, in reading order. */
    List<String> newSkills(String proposed, ProfileCorpus profile) {
        Set<String> found = new LinkedHashSet<>();
        Set<String> seenFolded = new LinkedHashSet<>();
        boolean[] covered = new boolean[proposed.length()];

        for (SkillDictionary.Mention mention : dictionary.findIn(proposed)) {
            markCovered(covered, mention.start(), mention.end());
            if (!profile.mentions(mention.skill()) && seenFolded.add(mention.skill().canonical().toLowerCase(Locale.ROOT))) {
                found.add(mention.written());
            }
        }
        for (Pattern pattern : List.of(TECH_SYMBOL, CAMEL_CASE, ACRONYM, CAPITALIZED)) {
            Matcher m = pattern.matcher(proposed);
            while (m.find()) {
                if (isCovered(covered, m.start(), m.end())) {
                    continue;
                }
                markCovered(covered, m.start(), m.end());
                String token = m.group();
                if (pattern == CAPITALIZED && startsSentence(proposed, m.start())) {
                    continue;
                }
                String key = token.toLowerCase(Locale.ROOT);
                if (NOT_SKILLS.contains(key) || profile.mentions(token)) {
                    continue;
                }
                // A known skill spelled differently ("Postgres" for "PostgreSQL") is fine if the profile has it.
                boolean knownAndPresent = dictionary.lookup(token).map(profile::mentions).orElse(false);
                if (!knownAndPresent && seenFolded.add(key)) {
                    found.add(token);
                }
            }
        }
        return List.copyOf(found);
    }

    /** Numbers of the proposed text missing from the original (or, for a new bullet, from the profile). */
    List<String> newNumbers(String proposed, String original, ProfileCorpus profile) {
        Set<String> reference = original == null ? profile.numbers() : NumberTokens.identities(original);
        Set<String> found = new LinkedHashSet<>();
        for (NumberTokens.NumberToken token : NumberTokens.find(proposed)) {
            if (!reference.contains(token.identity())) {
                found.add(token.written());
            }
        }
        return List.copyOf(found);
    }

    /** True for the first word of the text or of a sentence, where capitals are just grammar. */
    private static boolean startsSentence(String text, int index) {
        int i = index - 1;
        while (i >= 0 && Character.isWhitespace(text.charAt(i))) {
            i--;
        }
        return i < 0 || ".!?:;•-–—(\"“".indexOf(text.charAt(i)) >= 0;
    }

    private static void markCovered(boolean[] covered, int start, int end) {
        for (int i = start; i < Math.min(end, covered.length); i++) {
            covered[i] = true;
        }
    }

    private static boolean isCovered(boolean[] covered, int start, int end) {
        for (int i = start; i < Math.min(end, covered.length); i++) {
            if (covered[i]) {
                return true;
            }
        }
        return false;
    }
}
