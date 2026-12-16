package com.jobradar.tailoring.domain.selection;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.Track;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Which base CV a tailored CV starts from; v1's SummaryPicker rules, applied to tracks. */
class BaseCvChooserTest {

    private final Profile profile = Fixtures.profile();

    private static Posting posting(String title, String description) {
        return new Posting(UUID.randomUUID(), title, "Co", null, description, null);
    }

    @Test
    void theBestMatchingTrackDecides() {
        assertThat(choose(posting("Backend Engineer Intern", "Java and Spring"))).map(BaseCv::name).contains("Backend");
        assertThat(choose(posting("Graphics Engineer", "OpenGL rendering"))).map(BaseCv::name).contains("Graphics");
    }

    @Test
    void aRoleInTheTitleOutweighsKeywordsInTheDescription() {
        // "Graphics Engineer" in the title counts 3; java and spring in the description count 1 each.
        assertThat(choose(posting("Graphics Engineer", "java spring"))).map(BaseCv::name).contains("Graphics");
    }

    @Test
    void withoutAMatchingTrackTheBestAtsScoreWins() {
        Optional<BaseCv> chosen = BaseCvChooser.choose(profile, posting("Accountant", "maintain books"),
                cv -> cv.name().equals("Graphics") ? 70 : 40);
        assertThat(chosen).map(BaseCv::name).contains("Graphics");
    }

    @Test
    void inactiveTracksAreIgnoredAndNoBaseCvMeansNone() {
        Profile inactive = new Profile(profile.userId(), profile.header(), profile.bullets(), profile.baseCvs(),
                profile.tracks().stream().map(t -> new Track(t.id(), t.name(), t.roles(), t.keywords(), t.baseCvId(), false))
                        .toList());
        assertThat(BaseCvChooser.choose(inactive, posting("Graphics Engineer", ""),
                cv -> cv.name().equals("Backend") ? 50 : 10)).map(BaseCv::name).contains("Backend");
        Profile none = new Profile(profile.userId(), profile.header(), profile.bullets(), List.of(), List.of());
        assertThat(BaseCvChooser.choose(none, posting("Backend Engineer", ""), cv -> 0)).isEmpty();
    }

    private Optional<BaseCv> choose(Posting posting) {
        return BaseCvChooser.choose(profile, posting, cv -> 0);
    }
}
