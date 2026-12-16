package com.jobradar.agent.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.agent.domain.EmailTraceability.Checked;
import com.jobradar.agent.domain.EmailTraceability.Kind;
import com.jobradar.agent.domain.EmailTraceability.Sentence;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EmailTraceabilityTest {

    private static final Map<String, String> FACTS = Map.of(
            "b1", "Acme — Backend Intern: Built 15 REST services with Spring Boot, cutting latency by 40%",
            "education-1", "BSc Computer Engineering, German University in Cairo, 2021–2026");
    private static final String POSTING = "Junior Java Engineer at Valeo\nJoin our 2027 graduate programme.";

    private static Checked check(Sentence s) {
        return EmailTraceability.check(List.of(s), FACTS, POSTING).getFirst();
    }

    @Test
    void aClaimBackedByItsCitedFactIsTraceable() {
        Checked c = check(new Sentence("At Acme I built 15 REST services with Spring Boot.", Kind.CLAIM, List.of("b1")));

        assertThat(c.traceable()).isTrue();
        assertThat(c.issue()).isNull();
    }

    @Test
    void aNumberTheCitedFactsDoNotContainIsFlagged() {
        Checked c = check(new Sentence("I built 25 REST services with Spring Boot.", Kind.CLAIM, List.of("b1")));

        assertThat(c.traceable()).isFalse();
        assertThat(c.issue()).contains("25");
    }

    @Test
    void numbersFromThePostingAreAllowed() {
        Checked c = check(new Sentence("I would love to join the 2027 programme after building REST services.",
                Kind.CLAIM, List.of("b1")));

        assertThat(c.traceable()).isTrue();
    }

    @Test
    void aClaimWithoutCitationsOrWithInventedIdsIsFlagged() {
        assertThat(check(new Sentence("I am an expert in Kubernetes.", Kind.CLAIM, List.of())).issue())
                .contains("without citing");
        assertThat(check(new Sentence("I am an expert in Kubernetes.", Kind.CLAIM, List.of("b99"))).issue())
                .contains("not in your profile");
    }

    @Test
    void aClaimThatSharesNoWordsWithItsCitationIsFlagged() {
        Checked c = check(new Sentence("I led a team of designers.", Kind.CLAIM, List.of("b1")));

        assertThat(c.traceable()).isFalse();
        assertThat(c.issue()).contains("does not match");
    }

    @Test
    void courtesyNeedsNoSourceButMayNotStateNumbers() {
        assertThat(check(new Sentence("Thank you for your time.", Kind.COURTESY, List.of())).traceable()).isTrue();
        assertThat(check(new Sentence("I can start in 3 weeks.", Kind.COURTESY, List.of())).traceable()).isFalse();
    }
}
