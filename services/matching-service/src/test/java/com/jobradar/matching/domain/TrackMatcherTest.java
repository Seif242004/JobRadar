package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.matching.Fixtures;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackMatcherTest {

    private final Track backend = new Track(UUID.randomUUID(), "Backend", List.of("Backend Engineer", "Backend Developer"),
            List.of("java", "spring"));
    private final Track ai = new Track(UUID.randomUUID(), "AI", List.of("Machine Learning Engineer"),
            List.of("pytorch", "llm", "python"));

    @Test
    void aRoleInTheTitleWins() {
        var posting = Fixtures.posting("Junior Backend Engineer", "Cairo", null, "Python scripting is a plus.");

        assertThat(TrackMatcher.bestTrack(List.of(ai, backend), posting)).contains(backend);
    }

    @Test
    void keywordsDecideWhenNoRoleIsNamed() {
        var posting = Fixtures.posting("Software Engineer Intern", "Cairo", null, "You will fine-tune an LLM with PyTorch.");

        assertThat(TrackMatcher.bestTrack(List.of(backend, ai), posting)).contains(ai);
    }

    @Test
    void aKeywordInTheTitleCountsMoreThanInTheDescription() {
        var posting = Fixtures.posting("Java Developer", "Cairo", null, "Python, PyTorch and LLM experience.");

        assertThat(TrackMatcher.score(backend, "java developer", "python and pytorch experience."))
                .isEqualTo(TrackMatcher.KEYWORD_IN_TITLE);
        // Three description keywords (3) beat one title keyword (2).
        assertThat(TrackMatcher.bestTrack(List.of(backend, ai), posting)).contains(ai);
    }

    @Test
    void noTrackWhenNothingMatches() {
        var posting = Fixtures.posting("Graphic Designer", "Cairo", null, "Figma.");

        assertThat(TrackMatcher.bestTrack(List.of(backend, ai), posting)).isEmpty();
        assertThat(TrackMatcher.bestTrack(List.of(), posting)).isEmpty();
    }

    @Test
    void tiesKeepTheUsersOrder() {
        Track other = new Track(UUID.randomUUID(), "Other", List.of(), List.of("java"));
        var posting = Fixtures.posting("Engineer", "Cairo", null, "Java.");

        assertThat(TrackMatcher.bestTrack(List.of(other, backend), posting)).contains(other);
    }
}
