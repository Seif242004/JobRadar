package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PostingBriefTest {

    @Test
    void skipsTheSectionHeadingAndKeepsTheOpening() {
        String brief = PostingBrief.of("About the job\n\nAcme builds payment rails for Cairo's banks. You will own our Java APIs.");

        assertThat(brief).isEqualTo("Acme builds payment rails for Cairo's banks. You will own our Java APIs.");
    }

    @Test
    void dropsMarkupListMarksAndEntities() {
        String brief = PostingBrief.of("<p><strong>Job Description:</strong></p><ul><li>Build &amp; ship Spring services</li>"
                + "<li>Mentor juniors</li></ul>");

        assertThat(brief).isEqualTo("Build & ship Spring services. Mentor juniors");
    }

    @Test
    void cutsLongTextAtAWordNearTheLimit() {
        String brief = PostingBrief.of("word ".repeat(100));

        assertThat(brief).endsWith("…").doesNotEndWith(" …");
        assertThat(brief.length()).isLessThanOrEqualTo(PostingBrief.MAX + 1);
    }

    @Test
    void prefersTheEndOfASentenceWhenOneIsNearTheLimit() {
        String first = "We are looking for a backend engineer who enjoys clean APIs and measurable results in production"
                + " systems that serve millions of requests every single day.";
        String brief = PostingBrief.of(first + " " + "More detail follows here about the team and the stack. ".repeat(5));

        assertThat(brief).endsWith(".").doesNotContain("…");
    }

    @Test
    void isNullWhenThereIsNothingToShow() {
        assertThat(PostingBrief.of(null)).isNull();
        assertThat(PostingBrief.of("  ")).isNull();
        assertThat(PostingBrief.of("Description:\n\n")).isNull();
    }
}
