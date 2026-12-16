package com.jobradar.tailoring.domain.ats;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SkillDictionaryTest {

    private final SkillDictionary skills = SkillDictionary.of(
            "Java", "JavaScript|js", "C++|cpp", "!C", "!Go|golang", "!Spring", "Spring Boot", "PostgreSQL|postgres",
            "# a comment", "Node.js|nodejs|!Node");

    @Test
    void respectsWordBoundaries() {
        assertThat(skills.findIn("JavaScript and C++").stream().map(SkillDictionary.Skill::canonical))
                .containsExactly("JavaScript", "C++");
        assertThat(skills.findIn("Java").stream().map(SkillDictionary.Skill::canonical)).containsExactly("Java");
    }

    @Test
    void theLongestSpellingWins() {
        assertThat(skills.findIn("Built Spring Boot apps").stream().map(SkillDictionary.Skill::canonical))
                .containsExactly("Spring Boot");
    }

    @Test
    void caseSensitiveAliasesOnlyMatchTheirCapitalisation() {
        assertThat(skills.findIn("we go live in spring")).isEmpty();
        assertThat(skills.findIn("Written in Go").stream().map(SkillDictionary.Skill::canonical)).containsExactly("Go");
        assertThat(skills.findIn("uses golang").stream().map(SkillDictionary.Skill::canonical)).containsExactly("Go");
    }

    @Test
    void looksUpAliasesAndKnowsSkillTokens() {
        assertThat(skills.lookup("postgres")).map(SkillDictionary.Skill::canonical).contains("PostgreSQL");
        assertThat(skills.lookup("Cobol")).isEmpty();
        assertThat(skills.isSkillToken("cpp")).isTrue();
        assertThat(skills.isSkillToken("backend")).isFalse();
        assertThat(skills.size()).isEqualTo(9);
    }

    @Test
    void theShippedDictionaryParses() {
        assertThat(com.jobradar.tailoring.Fixtures.skills().size()).isGreaterThan(200);
    }
}
