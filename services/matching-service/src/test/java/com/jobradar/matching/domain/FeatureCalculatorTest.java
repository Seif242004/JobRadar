package com.jobradar.matching.domain;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.jobradar.matching.Fixtures;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FeatureCalculatorTest {

    private final MatchingPreferences user = Fixtures.student();

    @Test
    void computesEveryFeatureOfTheDocumentedVector() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofHours(3));
        var nearest = List.of(new NearBullet(UUID.randomUUID(), "a", 0.61), new NearBullet(UUID.randomUUID(), "b", 0.52));

        Features f = FeatureCalculator.compute(posting, user, List.of("ACME"), nearest, 72.5, 0.7, NOW);

        assertThat(f.embeddingFit()).isCloseTo(0.725, within(1e-9));
        assertThat(f.bestBulletSimilarity()).isCloseTo(0.61, within(1e-9));
        assertThat(f.titleRoleMatch()).isCloseTo(0.5, within(1e-9)); // "backend" yes, "engineer" no ("engineering")
        assertThat(f.levelMatch()).isEqualTo(1.0); // "intern" in the title
        assertThat(f.locationMatch()).isEqualTo(1.0); // Cairo is one of the user's cities
        assertThat(f.watchlisted()).isEqualTo(1.0);
        assertThat(f.sourcePrior()).isEqualTo(0.7);
        assertThat(f.ageHours()).isCloseTo(3.0, within(1e-9));
        assertThat(f.descriptionLength()).isEqualTo(46);
        assertThat(f.llmFit()).isNull();
        assertThat(f.toMap()).containsKeys("embeddingFit", "bestBulletSimilarity", "titleRoleMatch", "levelMatch",
                "locationMatch", "watchlisted", "sourcePrior", "ageHours", "descriptionLength", "llmFit");
    }

    @Test
    void withoutEmbeddingsTheSimilarityFeaturesAreZero() {
        Features f = FeatureCalculator.compute(Fixtures.internship(Duration.ZERO), user, List.of(), List.of(), null, 0.5, NOW);

        assertThat(f.embeddingFit()).isZero();
        assertThat(f.bestBulletSimilarity()).isZero();
        assertThat(f.watchlisted()).isZero();
    }

    @Test
    void theLlmFitIsAddedOnTheZeroToOneScale() {
        Features f = FeatureCalculator.compute(Fixtures.internship(Duration.ZERO), user, List.of(), List.of(), null, 0.5, NOW);

        assertThat(f.withLlmFit(84.0).llmFit()).isCloseTo(0.84, within(1e-9));
        assertThat(f.withLlmFit(null).toMap()).containsEntry("llmFit", null);
    }

    @Test
    void levelMatchUsesIngestionsLevelThenTheTextAndIsHalfWhenUnknown() {
        var senior = new PostingSnapshot(UUID.randomUUID(), "Engineer", "X", "Cairo", null, "SENIOR", null, "", 0, null,
                null, null, null, NOW, null);
        var plain = Fixtures.posting("Software Engineer", "Cairo", null, "Build services.");

        assertThat(FeatureCalculator.levelMatch(senior, user)).isZero();
        assertThat(FeatureCalculator.levelMatch(plain, user)).isEqualTo(0.5);
        assertThat(FeatureCalculator.levelMatch(plain, MatchingPreferences.any())).isEqualTo(1.0);
    }

    @Test
    void remoteRolesOutsideTheUsersCitiesScoreBetweenLocalAndElsewhere() {
        assertThat(FeatureCalculator.locationMatch(Fixtures.posting("X", "Remote - EMEA", "REMOTE", ""), user)).isEqualTo(0.75);
        assertThat(FeatureCalculator.locationMatch(Fixtures.posting("X", "Giza", "ONSITE", ""), user)).isEqualTo(0.5);
    }

    @Test
    void companyNamesAreComparedWithoutPunctuationOrCase() {
        assertThat(FeatureCalculator.watchlisted("Acme, Inc.", List.of("acme inc"))).isTrue();
        assertThat(FeatureCalculator.watchlisted("Acme", List.of("Acme Labs"))).isFalse();
        assertThat(FeatureCalculator.watchlisted(null, List.of("Acme"))).isFalse();
    }

    @Test
    void titleRoleMatchTakesTheBestRole() {
        assertThat(FeatureCalculator.titleRoleMatch("Junior Backend Engineer", List.of("Data Scientist", "Backend Engineer")))
                .isEqualTo(1.0);
        assertThat(FeatureCalculator.titleRoleMatch("Accountant", List.of("Backend Engineer"))).isZero();
    }
}
