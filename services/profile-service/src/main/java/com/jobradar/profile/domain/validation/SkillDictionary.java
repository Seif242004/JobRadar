package com.jobradar.profile.domain.validation;

import com.jobradar.profile.domain.Texts;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A curated list of technologies and skills, each with its aliases ({@code PostgreSQL|postgres}).
 *
 * <p>Built from {@code skills/skills.txt}: one skill per line, the first spelling is the canonical
 * name, {@code |} separates aliases, {@code #} starts a comment. Matching respects word boundaries,
 * so "Java" does not match inside "JavaScript" and "C++" works. It is case-insensitive except for
 * aliases prefixed with {@code !}: skills named like ordinary words ("Go", "Swift", "React", "Spring",
 * "Excel") only count when written with their capitalisation, so "go live in spring" is not a skill.
 */
public final class SkillDictionary {

    /** A skill and every spelling that refers to it (folded to lower case). */
    public record Skill(String canonical, List<String> aliases) {

        /** Whether any spelling of this skill occurs in an already folded text (case-insensitively). */
        boolean occursIn(String foldedText) {
            for (String alias : aliases) {
                if (boundaryPattern(alias, false).matcher(foldedText).find()) {
                    return true;
                }
            }
            return false;
        }
    }

    /** One place in a text where a skill is mentioned. */
    public record Mention(Skill skill, String written, int start, int end) {}

    private record Entry(Skill skill, String alias, boolean caseSensitive, Pattern pattern) {}

    private final List<Skill> skills;
    private final List<Entry> entries;

    private SkillDictionary(List<Skill> skills, List<Entry> entries) {
        this.skills = List.copyOf(skills);
        List<Entry> sorted = new ArrayList<>(entries);
        // Longest spelling first, so "spring boot" claims its span before "spring" does.
        sorted.sort(Comparator.comparingInt((Entry e) -> e.alias().length()).reversed());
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
            String[] parts = line.split("\\|");
            List<String> folded = new ArrayList<>();
            List<String[]> spellings = new ArrayList<>();
            for (String part : parts) {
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
                String alias = caseSensitive ? spelling[0] : Texts.fold(spelling[0]);
                entries.add(new Entry(skill, alias, caseSensitive, boundaryPattern(alias, caseSensitive)));
            }
        }
        return new SkillDictionary(skills, entries);
    }

    public static SkillDictionary of(String... lines) {
        return parse(List.of(lines));
    }

    /** Non-overlapping mentions in the text, in reading order. */
    public List<Mention> findIn(String text) {
        String folded = Texts.fold(text);
        boolean[] taken = new boolean[Math.max(folded.length(), text.length())];
        List<Mention> mentions = new ArrayList<>();
        for (Entry entry : entries) {
            Matcher m = entry.pattern().matcher(entry.caseSensitive() ? text : folded);
            while (m.find()) {
                if (isFree(taken, m.start(), m.end())) {
                    for (int i = m.start(); i < m.end(); i++) {
                        taken[i] = true;
                    }
                    String written = m.end() <= text.length() ? text.substring(m.start(), m.end()) : m.group();
                    mentions.add(new Mention(entry.skill(), written, m.start(), m.end()));
                }
            }
        }
        mentions.sort(Comparator.comparingInt(Mention::start));
        return mentions;
    }

    /** The skill a single token names, if the dictionary knows it. */
    public Optional<Skill> lookup(String token) {
        String folded = Texts.fold(token.strip());
        return skills.stream().filter(s -> s.aliases().contains(folded)).findFirst();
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
    static Pattern boundaryPattern(String alias, boolean caseSensitive) {
        String body = caseSensitive ? Pattern.quote(alias) : Pattern.quote(Texts.fold(alias));
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + body + "(?![\\p{L}\\p{N}+#])");
    }
}
