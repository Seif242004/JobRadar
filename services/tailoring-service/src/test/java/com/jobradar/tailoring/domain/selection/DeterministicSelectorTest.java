package com.jobradar.tailoring.domain.selection;

import static com.jobradar.tailoring.Fixtures.DRAFT;
import static com.jobradar.tailoring.Fixtures.E1;
import static com.jobradar.tailoring.Fixtures.E2;
import static com.jobradar.tailoring.Fixtures.E4;
import static com.jobradar.tailoring.Fixtures.P3;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.ats.AtsScorer;
import com.jobradar.tailoring.domain.ats.PostingKeywords;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.Profile;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The fallback selector (v1's BulletSelector without a model): deterministic and relevance-ordered. */
class DeterministicSelectorTest {

    private final SkillDictionary skills = Fixtures.skills();
    private final DeterministicSelector selector = new DeterministicSelector(skills,
            new BulletBalancer(CvShape.defaults()));
    private final Profile profile = Fixtures.profile();
    private final PostingKeywords keywords = new AtsScorer(skills).keywords(Fixtures.posting().title(),
            Fixtures.posting().description());

    @Test
    void theMostRelevantBulletComesFirstAndUnconfirmedOnesNeverAppear() {
        List<UUID> ranked = selector.rank(profile, keywords, Optional.empty(), 2026);
        assertThat(ranked.getFirst()).isEqualTo(E1);
        assertThat(ranked).doesNotContain(DRAFT).doesNotHaveDuplicates();
        // Every confirmed bullet is offered, so the page-fit step can fill the page.
        assertThat(ranked).hasSize(profile.selectableBullets().size());
    }

    @Test
    void theSameInputGivesTheSameRanking() {
        assertThat(selector.rank(profile, keywords, Optional.empty(), 2026))
                .isEqualTo(selector.rank(profile, keywords, Optional.empty(), 2026));
    }

    @Test
    void postingSkillsOutweighPriority() {
        double docker = selector.score(profile.bullet(E2).orElseThrow(), profile, keywords, Set.of(), 2026);
        double review = selector.score(profile.bullet(E4).orElseThrow(), profile, keywords, Set.of(), 2026);
        assertThat(docker).isGreaterThan(review);
    }

    @Test
    void theChosenBaseCvLiftsItsOwnBullets() {
        BaseCv graphics = profile.baseCv(Fixtures.GRAPHICS_CV).orElseThrow();
        double without = selector.score(profile.bullet(P3).orElseThrow(), profile, keywords, Set.of(), 2026);
        double with = selector.score(profile.bullet(P3).orElseThrow(), profile, keywords,
                Set.copyOf(graphics.bulletIds()), 2026);
        assertThat(with - without).isEqualTo(DeterministicSelector.BASE_CV_BONUS);
    }

    @Test
    void recentWorkScoresHigherThanOldWork() {
        // FitCrew is ongoing ("Present"), the ray tracer ended in 2022.
        assertThat(DeterministicSelector.recency(profile.bullet(Fixtures.P1).orElseThrow(), profile, 2026))
                .isEqualTo(DeterministicSelector.MAX_RECENCY);
        assertThat(DeterministicSelector.recency(profile.bullet(P3).orElseThrow(), profile, 2026)).isZero();
        assertThat(DeterministicSelector.recency(profile.bullet(E1).orElseThrow(), profile, 2026)).isEqualTo(1.5);
    }

    @Test
    void readsTheEndYearOfPrintedDates() {
        assertThat(DeterministicSelector.endYear("Jun 2024 – Present", 2026)).hasValue(2026);
        assertThat(DeterministicSelector.endYear("2019–2021", 2026)).hasValue(2021);
        assertThat(DeterministicSelector.endYear("Summer", 2026)).isEmpty();
        assertThat(DeterministicSelector.endYear(null, 2026)).isEmpty();
    }
}
