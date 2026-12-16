package com.jobradar.tailoring.domain.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Ported from v1's AtsScorerTests (tokenizer part). */
class TokensTest {

    @Test
    void keepsTokensOfTechnicalNames() {
        assertThat(Tokens.of("C++ and C#, Node.js; .NET")).contains("c++", "c#", "node.js", "net");
    }

    @Test
    void dropsStopwordsNumbersAndSingleLettersButKeepsC() {
        assertThat(Tokens.of("We use C and 3 a x languages in 2025")).containsExactly("c", "languages");
    }

    @Test
    void aSentenceEndingDotIsNotPartOfTheWord() {
        assertThat(Tokens.of("We ship Java. Then Kotlin.")).containsExactly("ship", "java", "kotlin");
    }

    @Test
    void runsBreakAtPunctuationAndStopwords() {
        assertThat(Tokens.runs("Design REST APIs, tune PostgreSQL queries"))
                .containsExactly(List.of("design", "rest", "apis"), List.of("tune", "postgresql", "queries"));
        assertThat(Tokens.runs("event-driven systems")).containsExactly(List.of("event", "driven", "systems"));
        assertThat(Tokens.runs(null)).isEmpty();
    }

    @Test
    void foldRemovesAccentsAndCase() {
        assertThat(Texts.fold("Expérience")).isEqualTo("experience");
        assertThat(Texts.collapse("  a   b\n c ")).isEqualTo("a b c");
    }
}
