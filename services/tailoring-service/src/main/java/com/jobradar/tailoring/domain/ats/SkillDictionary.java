package com.jobradar.tailoring.domain.ats;

import com.jobradar.tailoring.domain.text.Texts;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A curated list of technologies and skills, each with its aliases ({@code PostgreSQL|postgres}).
 * Same format and matching rules as profile-service's dictionary, so both services agree on what
 * counts as a skill.
 *
 * <p>One skill per line: the first spelling is the canonical name, {@code |} separates aliases,
 * {@code #} starts a comment. Matching respects word boundaries ("Java" does not match inside
 * "JavaScript", "C++" works) and is case-insensitive except for aliases prefixed with {@code !}:
 * skills named like ordinary words ("Go", "Swift", "Spring", "REST") only count when written with
 * their capitalisation, so "go live in spring" names no skill.
 */
public final class SkillDictionary {

    /** A skill and every spelling that refers to it (folded to lower case). */
    public record Skill(String canonical, List<String> aliases) {}

    private record Entry(Skill skill, boolean caseSensitive, Pattern pattern) {}

    private final List<Skill> skills;
    private final List<Entry> entries;

    private SkillDictionary(List<Skill> skills, List<Entry> entries) {
        this.skills = List.copyOf(skills);
        List<Entry> sorted = new ArrayList<>(entries);
        // Longest spelling first, so "spring boot" claims its span before "spring" does.
        sorted.sort(Comparator.comparingInt((Entry e) -> e.pattern().pattern().length()).reversed());
        this.entries = List.copyOf(sorted);
    }

    public static SkillDictionary parse(List<String> lines) {
        List<Skill> skills = new ArrayList<>();
        List<Entry> entries = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.startsWith("#") ? "" : raw.replaceAll("\\s+#.*$", "");
            if (line.isBlank()) {
                continue;
            }
            List<String> folded = new ArrayList<>();
            List<String[]> spellings = new ArrayList<>();
            for (String part : line.split("\\|")) {
                String spelling = part.strip();
                boolean caseSensitive = spelling.startsWith("!");
                spelling = caseSensitive ? spelling.substring(1).strip() : spelling;
                if (spelling.isEmpty()) {
                    continue;
                }
                String f = Texts.fold(spelling);
                if (!folded.contains(f)) {
                    folded.add(f);
                }
                spellings.add(new String[] {spelling, caseSensitive ? "!" : ""});
            }
            if (folded.isEmpty()) {
                continue;
            }
            Skill skill = new Skill(spellings.getFirst()[0], List.copyOf(folded));
            skills.add(skill);
            for (String[] spelling : spellings) {
                boolean caseSensitive = !spelling[1].isEmpty();
                entries.add(new Entry(skill, caseSensitive, boundaryPattern(spelling[0], caseSensitive)));
            }
        }
        return new SkillDictionary(skills, entries);
    }

    public static SkillDictionary of(String... lines) {
        return parse(List.of(lines));
    }

    /** The distinct skills mentioned in the text, in reading order. */
    public List<Skill> findIn(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        String folded = Texts.fold(text);
        record Hit(Skill skill, int start) {}
        boolean[] taken = new boolean[Math.max(folded.length(), text.length()) + 1];
        List<Hit> hits = new ArrayList<>();
        for (Entry entry : entries) {
            Matcher m = entry.pattern().matcher(entry.caseSensitive() ? text : folded);
            while (m.find()) {
                if (isFree(taken, m.start(), m.end())) {
                    for (int i = m.start(); i < m.end(); i++) {
                        taken[i] = true;
                    }
                    hits.add(new Hit(entry.skill(), m.start()));
                }
            }
        }
        hits.sort(Comparator.comparingInt(Hit::start));
        Set<Skill> ordered = new LinkedHashSet<>();
        hits.forEach(h -> ordered.add(h.skill()));
        return List.copyOf(ordered);
    }

    /** Whether the text mentions the skill under any of its spellings. */
    public boolean mentions(String text, Skill skill) {
        return findIn(text).contains(skill);
    }

    /** The skill a single label names ("postgres" → PostgreSQL), if the dictionary knows it. */
    public Optional<Skill> lookup(String label) {
        if (label == null) {
            return Optional.empty();
        }
        String folded = Texts.fold(label.strip());
        return skills.stream().filter(s -> s.aliases().contains(folded)).findFirst();
    }

    /** Whether a lower-case token is one spelling of some skill ("docker", "c++"). */
    public boolean isSkillToken(String token) {
        return skills.stream().anyMatch(s -> s.aliases().contains(token));
    }

    public int size() {
        return skills.size();
    }

    private static boolean isFree(boolean[] taken, int start, int end) {
        for (int i = start; i < end; i++) {
            if (taken[i]) {
                return false;
            }
        }
        return true;
    }

    /** A pattern that only matches the spelling as a whole word ("C" not in "C++", "Java" not in "JavaScript"). */
    static Pattern boundaryPattern(String spelling, boolean caseSensitive) {
        String body = Pattern.quote(caseSensitive ? spelling : Texts.fold(spelling));
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + body + "(?![\\p{L}\\p{N}+#])");
    }
}
