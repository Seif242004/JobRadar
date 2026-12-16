package com.jobradar.tailoring.domain.selection;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.BulletStatus;
import com.jobradar.tailoring.domain.profile.CvHeader;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class HeadlineOptionsTest {

    @Test
    void theHeadersHeadlineAndShortConfirmedSummaryLinesAreTheOnlyOptions() {
        HeadlineOptions options = HeadlineOptions.of(Fixtures.profile());
        assertThat(options.options()).extracting(HeadlineOptions.Option::text)
                .containsExactly("Computer engineering student", "Backend developer focused on reliable Java services");
        assertThat(options.defaultOption()).map(HeadlineOptions.Option::text).contains("Computer engineering student");
        assertThat(options.find(Fixtures.O1.toString())).map(HeadlineOptions.Option::bulletId).contains(Fixtures.O1);
        assertThat(options.find("made up")).isEmpty();
    }

    @Test
    void draftsAndLongLinesAreNotOffered() {
        Profile profile = new Profile(Fixtures.USER, CvHeader.empty(), List.of(
                new ProfileBullet(UUID.randomUUID(), BulletSection.OTHER, null, "Unconfirmed summary", List.of(),
                        List.of(), 3, 0, BulletStatus.DRAFT, null),
                Fixtures.bullet(UUID.randomUUID(), BulletSection.OTHER, null, "x".repeat(141), List.of(), 3, 1)),
                List.of(), List.of());
        HeadlineOptions options = HeadlineOptions.of(profile);
        assertThat(options.isEmpty()).isTrue();
        assertThat(options.defaultOption()).isEmpty();
    }
}
