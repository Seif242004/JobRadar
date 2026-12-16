package com.jobradar.profile.domain.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class SkillDictionaryTest {

    private final SkillDictionary dictionary = SkillDictionary.of(
            "# comment line",
            "Java",
            "JavaScript|js",
            "Spring Boot",
            "!Spring|spring framework",
            "PostgreSQL|postgres",
            "C++|cpp",
            "!C",
            "!Go|golang",
            "Node.js|nodejs|!Node");

    @Test
    void matchesWholeWordsOnly() {
        assertThat(dictionary.findIn("Wrote JavaScript and Java"))
                .extracting(m -> m.skill().canonical())
                .containsExactly("JavaScript", "Java");
    }

    @Test
    void longestSpellingWins() {
        assertThat(dictionary.findIn("Built services with Spring Boot"))
                .extracting(m -> m.skill().canonical())
                .containsExactly("Spring Boot");
    }

    @Test
    void symbolsArePartOfTheName() {
        assertThat(dictionary.findIn("Low-level C++ and some C"))
                .extracting(m -> m.skill().canonical())
                .containsExactly("C++", "C");
        assertThat(dictionary.findIn("Node.js services")).extracting(m -> m.skill().canonical())
                .containsExactly("Node.js");
    }

    @Test
    void caseSensitiveAliasesIgnoreOrdinaryWords() {
        assertThat(dictionary.findIn("we go live in spring")).isEmpty();
        assertThat(dictionary.findIn("Rewrote the API in Go")).extracting(m -> m.skill().canonical())
                .containsExactly("Go");
    }

    @Test
    void aliasesAreCaseInsensitiveAndMapToTheCanonicalName() {
        assertThat(dictionary.findIn("tuned POSTGRES indexes")).extracting(m -> m.skill().canonical())
                .containsExactly("PostgreSQL");
        assertThat(dictionary.lookup("Postgres")).map(SkillDictionary.Skill::canonical).contains("PostgreSQL");
    }

    @Test
    void theShippedDictionaryLoadsAndKnowsTheCommonStack() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/skills/skills.txt")) {
            SkillDictionary shipped = SkillDictionary.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
            assertThat(shipped.size()).isGreaterThan(200);
            assertThat(shipped.findIn("Spring Boot, Kafka, Kubernetes and PyTorch on AWS"))
                    .extracting(m -> m.skill().canonical())
                    .containsExactly("Spring Boot", "Kafka", "Kubernetes", "PyTorch", "AWS");
            assertThat(shipped.findIn("I go to the rest of the team to react quickly")).isEmpty();
        }
    }
}
