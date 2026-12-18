package com.jobradar.tailoring.domain.ats;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import org.junit.jupiter.api.Test;

/** Ported from v1's AtsScorerTests and AtsCheckerTests, on v2's weighted keywords. */
class AtsScorerTest {

    private final AtsScorer scorer = new AtsScorer(Fixtures.skills());

    private static final String FULL_CV = """
            JANE DOE
            jane@example.com
            EXPERIENCE
            Built Java services in Docker for a backend team
            EDUCATION
            German University in Cairo
            SKILLS
            Java, Docker
            """;

    @Test
    void keywordsComeFromThePostingSkillsFirstThenTitleThenRepeatedWords() {
        PostingKeywords keywords = scorer.keywords("Java Backend Engineer",
                "You will ship docker images. Docker experience matters. Postgres is nice.");
        // Skills mentioned even once (Postgres) count; title words follow; "docker" is a skill, not a term.
        assertThat(keywords.texts()).containsExactly("Java", "Docker", "PostgreSQL", "backend", "engineer");
    }

    @Test
    void scoresTheWeightedShareOfKeywordsPlusSections() {
        PostingKeywords keywords = scorer.keywords("Java Backend Engineer",
                "You will ship docker images. Docker experience matters.");
        AtsResult result = scorer.score(keywords, FULL_CV);
        // Java(2) Docker(2) backend(2) found, engineer(2) missing: 75% coverage; all four sections present.
        assertThat(result.keywordCoverage()).isEqualTo(75.0);
        assertThat(result.sectionsMissing()).isEmpty();
        assertThat(result.score()).isEqualTo(78.8);
        assertThat(result.matched()).containsExactly("Java", "Docker", "backend");
        // "engineer" still lowers the score but is not listed: only named skills are.
        assertThat(result.missing()).isEmpty();
    }

    @Test
    void onlyMissingSkillsAreListed() {
        PostingKeywords keywords = scorer.keywords("Platform Engineer", "Kubernetes clusters. Kubernetes clusters.");
        AtsResult result = scorer.score(keywords, "nothing relevant");
        assertThat(result.missing()).containsExactly("Kubernetes");
    }

    @Test
    void genericPostingWordsAreNotKeywords() {
        PostingKeywords keywords = scorer.keywords("Software Engineer",
                "Graduated in computer science. Technical development. Graduated in computer science. "
                        + "Technical development of business solutions. Business solutions.");
        assertThat(keywords.texts()).doesNotContain("graduated", "computer science", "technical", "development",
                "business solutions");
    }

    @Test
    void aCvWithoutStandardHeadingsOrEmailLosesTheSectionShare() {
        PostingKeywords keywords = scorer.keywords("Java Developer", "");
        AtsResult result = scorer.score(keywords, "Java developer with no headings");
        assertThat(result.sectionsMissing())
                .containsExactly("Experience or Projects", "Education", "Skills", "Contact e-mail");
        assertThat(result.score()).isEqualTo(85.0);
    }

    @Test
    void aPostingWithoutKeywordsScoresOnlyTheSections() {
        AtsResult result = scorer.score(scorer.keywords("", ""), FULL_CV);
        assertThat(result.keywordCoverage()).isZero();
        assertThat(result.score()).isEqualTo(15.0);
        assertThat(scorer.score(scorer.keywords(null, null), null).score()).isZero();
    }

    @Test
    void keywordsAreCapped() {
        StringBuilder description = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            description.append("word").append(i).append(" word").append(i).append(". ");
        }
        assertThat(scorer.keywords("Engineer", description.toString()).keywords()).hasSize(PostingKeywords.MAX_KEYWORDS);
    }

    @Test
    void repeatedNounPhrasesBecomeKeywords() {
        PostingKeywords keywords = scorer.keywords("Intern",
                "We build distributed systems. Distributed systems are fun.");
        assertThat(keywords.texts()).contains("distributed systems");
        AtsResult result = scorer.score(keywords, "Worked on distributed systems");
        assertThat(result.matched()).contains("distributed systems");
    }

    @Test
    void positionWordsEmailsAndPartsOfSkillNamesAreNotKeywords() {
        PostingKeywords keywords = scorer.keywords("Junior Backend Engineer (Hybrid)", """
                We are hiring a junior backend engineer for Spring Boot services. Spring Boot and Kafka daily.
                Hybrid from Cairo. Send your CV to careers@acme-fintech.example or careers@acme-fintech.example.""");

        assertThat(keywords.texts()).contains("Spring Boot", "Kafka", "backend", "engineer")
                .doesNotContain("junior", "hybrid", "boot", "spring", "acme", "careers", "cairo");
    }
}
