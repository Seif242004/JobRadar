package com.jobradar.agent.domain.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PromptTemplateTest {

    @Test
    void substitutesVariables() {
        PromptTemplate t = PromptTemplate.compile("t", "Today is {{ weekday }}, {{today}}.");

        assertThat(t.render(Map.of("weekday", "Wednesday", "today", "2026-12-16")))
                .isEqualTo("Today is Wednesday, 2026-12-16.\n");
    }

    @Test
    void rendersTheThenBranchOnlyForPresentNonBlankValues() {
        PromptTemplate t = PromptTemplate.compile("t", "A{{#if postingId}} posting {{postingId}}{{else}} none{{/if}}.");

        assertThat(t.render(Map.of("postingId", "p-1"))).isEqualTo("A posting p-1.\n");
        assertThat(t.render(Map.of("postingId", "  "))).isEqualTo("A none.\n");
    }

    @Test
    void blocksNest() {
        PromptTemplate t = PromptTemplate.compile("t", "{{#if a}}a{{#if b}}b{{/if}}{{/if}}");

        assertThat(t.render(Map.of("a", "x", "b", "y"))).isEqualTo("ab\n");
        assertThat(t.render(Map.of("a", "x", "b", ""))).isEqualTo("a\n");
        assertThat(t.render(Map.of("a", "", "b", "y"))).isEqualTo("\n");
    }

    @Test
    void commentsDisappearAndBlankLinesCollapse() {
        PromptTemplate t = PromptTemplate.compile("t", "{{! a comment }}one\n\n\n\n{{#if x}}x{{/if}}\n\ntwo");

        assertThat(t.render(Map.of("x", ""))).isEqualTo("one\n\ntwo\n");
    }

    @Test
    void aMissingVariableIsAnErrorNotAnEmptyString() {
        PromptTemplate t = PromptTemplate.compile("agent", "Hello {{name}}");

        assertThatThrownBy(() -> t.render(Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs a value for 'name'");
    }

    @Test
    void valuesAreInsertedLiterallyNeverEvaluated() {
        PromptTemplate t = PromptTemplate.compile("t", "Prefs: {{prefs}}");
        Map<String, String> values = new HashMap<>();
        values.put("prefs", "{{secret}} {{#if x}}");

        assertThat(t.render(values)).isEqualTo("Prefs: {{secret}} {{#if x}}\n");
    }

    @Test
    void syntaxErrorsFailAtCompileTime() {
        assertThatThrownBy(() -> PromptTemplate.compile("t", "{{#if a}}open"))
                .hasMessageContaining("never closed");
        assertThatThrownBy(() -> PromptTemplate.compile("t", "{{/if}}"))
                .hasMessageContaining("without an open");
        assertThatThrownBy(() -> PromptTemplate.compile("t", "{{else}}"))
                .hasMessageContaining("outside a block");
        assertThatThrownBy(() -> PromptTemplate.compile("t", "{{#each a}}{{/if}}"))
                .hasMessageContaining("unknown block");
        assertThatThrownBy(() -> PromptTemplate.compile("t", "{{#if a}}x{{else}}y{{else}}z{{/if}}"))
                .hasMessageContaining("second {{else}}");
        assertThatThrownBy(() -> PromptTemplate.compile("t", "{{1abc}}"))
                .hasMessageContaining("not a variable name");
    }
}
