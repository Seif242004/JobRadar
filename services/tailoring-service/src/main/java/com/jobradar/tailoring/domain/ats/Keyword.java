package com.jobradar.tailoring.domain.ats;

import java.util.List;

/**
 * One thing an applicant tracking system would look for, taken from the posting alone.
 *
 * @param text   what the user sees ("PostgreSQL", "distributed systems", "backend")
 * @param kind   how it was found, which decides how it is matched and how much it weighs
 * @param skill  the dictionary entry for {@link Kind#SKILL}, else null
 * @param tokens the words of a {@link Kind#PHRASE} or {@link Kind#TERM}
 */
public record Keyword(String text, Kind kind, SkillDictionary.Skill skill, List<String> tokens) {

    public enum Kind {
        /** A technology from the dictionary; matched under any of its spellings. */
        SKILL(2),
        /** A word of the posting's title; recruiters search by title. */
        TITLE_TERM(2),
        /** Two adjacent words repeated in the posting ("distributed systems"). */
        PHRASE(1),
        /** A word repeated in the description. */
        TERM(1);

        private final int weight;

        Kind(int weight) {
            this.weight = weight;
        }

        public int weight() {
            return weight;
        }
    }

    public Keyword {
        tokens = tokens == null ? List.of() : List.copyOf(tokens);
    }

    static Keyword skill(SkillDictionary.Skill skill) {
        return new Keyword(skill.canonical(), Kind.SKILL, skill, List.of());
    }

    static Keyword words(Kind kind, List<String> tokens) {
        return new Keyword(String.join(" ", tokens), kind, null, tokens);
    }
}
