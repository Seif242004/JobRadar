package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.Fixtures;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class AtsServiceTest {

    private final Harness harness = new Harness();

    @Test
    void scoresEveryBaseCvBestFirstAndCachesTheResult() {
        AtsService.AtsComparison comparison = harness.ats.compare(Fixtures.USER, Fixtures.POSTING);

        assertThat(comparison.postingId()).isEqualTo(Fixtures.POSTING);
        assertThat(comparison.results()).extracting(BaseCvScore::baseCvId)
                .containsExactly(Fixtures.BACKEND_CV, Fixtures.GRAPHICS_CV);
        BaseCvScore backend = comparison.results().getFirst();
        assertThat(backend.name()).isEqualTo("Backend");
        assertThat(backend.score()).isGreaterThan(comparison.results().get(1).score());
        assertThat(backend.matchedKeywords()).contains("Java", "Spring Boot", "Docker");
        assertThat(harness.reports.replaced).isEqualTo(1);

        // A second look within the TTL is served from the cache, even if the profile is gone.
        harness.profiles.clear();
        assertThat(harness.ats.compare(Fixtures.USER, Fixtures.POSTING)).isEqualTo(comparison);
        assertThat(harness.reports.replaced).isEqualTo(1);
    }

    @Test
    void anExpiredCacheIsRecomputed() {
        harness.reports.replace(Fixtures.USER, Fixtures.POSTING,
                List.of(new BaseCvScore(Fixtures.BACKEND_CV, "Old", 1.0, List.of(), List.of())),
                Fixtures.NOW.minus(harness.settings.atsCacheTtl()).minus(Duration.ofMinutes(1)));

        assertThat(harness.ats.compare(Fixtures.USER, Fixtures.POSTING).results()).hasSize(2);
    }

    @Test
    void theMissingKeywordListIsCapped() {
        assertThat(AtsService.limit(List.of(1, 2, 3, 4), 2)).containsExactly(1, 2);
        assertThat(AtsService.limit(List.of(1), 2)).containsExactly(1);
    }

    @Test
    void anUnknownPostingIs404() {
        assertThatThrownBy(() -> harness.ats.compare(Fixtures.USER, Fixtures.id("404")))
                .isInstanceOf(ApiException.class).hasMessageContaining("Posting");
    }
}
