package com.jobradar.tailoring.domain.selection;

import static com.jobradar.tailoring.Fixtures.DRAFT;
import static com.jobradar.tailoring.Fixtures.E1;
import static com.jobradar.tailoring.Fixtures.E2;
import static com.jobradar.tailoring.Fixtures.E3;
import static com.jobradar.tailoring.Fixtures.O1;
import static com.jobradar.tailoring.Fixtures.P1;
import static com.jobradar.tailoring.Fixtures.S1;
import static com.jobradar.tailoring.Fixtures.S2;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The no-invention validator; ported from v1's TailoringValidatorTests and extended with the count rules. */
class SelectionValidatorTest {

    private final SelectionValidator validator = new SelectionValidator(SelectionLimits.defaults());
    private final Profile profile = Fixtures.profile();

    @Test
    void acceptsConfirmedBulletsInAnyOrder() {
        assertThat(validator.validate(List.of(P1, E2, E1, S1), Optional.empty(), profile).valid()).isTrue();
    }

    @Test
    void rejectsAnIdThatDoesNotExist() {
        UUID invented = UUID.randomUUID();
        ValidationResult result = validator.validate(List.of(E1, E2, invented), Optional.empty(), profile);
        assertThat(result.valid()).isFalse();
        assertThat(result.summary()).contains(invented.toString()).contains("not in the profile");
    }

    @Test
    void rejectsAnUnconfirmedBullet() {
        // The draft exists in the profile but the user never confirmed it, so it must never reach a CV.
        ValidationResult result = validator.validate(List.of(E1, E2, DRAFT), Optional.empty(), profile);
        assertThat(result.valid()).isFalse();
        assertThat(result.summary()).contains("not confirmed");
    }

    @Test
    void rejectsDuplicatesEmptyAndNullSelections() {
        assertThat(validator.validate(List.of(E1, E2, E1), Optional.empty(), profile).summary()).contains("twice");
        assertThat(validator.validate(List.of(), Optional.empty(), profile).valid()).isFalse();
        assertThat(validator.validate(null, Optional.empty(), profile).valid()).isFalse();
        assertThat(validator.validate(Arrays.asList(E1, E2, null), Optional.empty(), profile).valid()).isFalse();
    }

    @Test
    void theHeadlineBulletCannotAlsoBeABullet() {
        ValidationResult result = validator.validate(List.of(E1, E2, O1), Optional.of(O1), profile);
        assertThat(result.summary()).contains("both the headline and a bullet");
    }

    @Test
    void tooFewBulletsOrNoWorkAtAllIsRejected() {
        assertThat(validator.validate(List.of(E1, E2), Optional.empty(), profile).summary()).contains("at least 3");
        assertThat(validator.validate(List.of(S1, S2, O1), Optional.empty(), profile).summary())
                .contains("no experience or project bullet");
    }

    @Test
    void aProfileWithFewerBulletsThanTheMinimumNeedsOnlyThoseItHas() {
        Profile small = new Profile(Fixtures.USER, Fixtures.header(),
                List.of(Fixtures.bullet(E1, BulletSection.EXPERIENCE, "Acme", "Built things", List.of(), 3, 0)),
                List.of(), List.of());
        assertThat(validator.validate(List.of(E1), Optional.empty(), small).valid()).isTrue();
    }

    @Test
    void capsBulletsPerJobAndSkillRows() {
        List<ProfileBullet> bullets = new ArrayList<>();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            bullets.add(Fixtures.bullet(id, BulletSection.EXPERIENCE, "Acme", "Did thing " + i, List.of(), 3, i));
        }
        List<UUID> skillIds = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            UUID id = UUID.randomUUID();
            skillIds.add(id);
            bullets.add(Fixtures.bullet(id, BulletSection.SKILL, null, "Row " + i + ": x", List.of(), 3, 10 + i));
        }
        Profile big = new Profile(Fixtures.USER, Fixtures.header(), bullets, List.of(), List.of());
        List<UUID> all = new ArrayList<>(ids);
        all.addAll(skillIds);
        ValidationResult result = validator.validate(all, Optional.empty(), big);
        assertThat(result.problems()).anyMatch(p -> p.startsWith("7 bullets from Acme"))
                .anyMatch(p -> p.startsWith("9 skill rows"));
        assertThat(validator.validate(List.of(E1, E2, E3), Optional.empty(), profile).valid()).isTrue();
    }
}
