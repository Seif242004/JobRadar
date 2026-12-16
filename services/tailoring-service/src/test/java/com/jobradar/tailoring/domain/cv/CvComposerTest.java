package com.jobradar.tailoring.domain.cv;

import static com.jobradar.tailoring.Fixtures.AW;
import static com.jobradar.tailoring.Fixtures.DRAFT;
import static com.jobradar.tailoring.Fixtures.E1;
import static com.jobradar.tailoring.Fixtures.E2;
import static com.jobradar.tailoring.Fixtures.P1;
import static com.jobradar.tailoring.Fixtures.P3;
import static com.jobradar.tailoring.Fixtures.S1;
import static com.jobradar.tailoring.Fixtures.S2;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.cv.CvDocument.EntriesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.SkillsSection;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The no-invention guarantee at the place the CV text is assembled (v1's NoInventionTests): every
 * line of the document is the profile's own text or a fixed heading.
 */
class CvComposerTest {

    private final Profile profile = Fixtures.profile();

    @Test
    void everyLineIsCopiedFromTheProfileOrIsAFixedHeading() {
        CvDocument document = CvComposer.compose(profile, List.of(E2, E1, P3, P1, S2, S1, AW), "Computer engineering student");

        List<String> allowed = new ArrayList<>(profile.bullets().stream().filter(ProfileBullet::selectable)
                .map(ProfileBullet::text).toList());
        allowed.addAll(List.of("Jane Doe", "Computer engineering student", "German University in Cairo",
                "B.Sc. Computer Engineering", "2021 – 2026", "GPA 3.5", "Spoken languages: Arabic (native), English (fluent)",
                Fixtures.ACME, "Jun 2025 – Sep 2025", "Software Engineering Intern", Fixtures.FITCREW,
                "2024 – Present", Fixtures.RAYTRACER, "2022"));
        List<String> headings = List.of(CvComposer.EDUCATION, CvComposer.EXPERIENCE, CvComposer.PROJECTS,
                CvComposer.SKILLS, CvComposer.AWARDS, CvComposer.ADDITIONAL);

        assertThat(document.name()).isIn(allowed);
        assertThat(document.headline()).isIn(allowed);
        for (CvDocument.CvSection section : document.sections()) {
            assertThat(section.title()).isIn(headings);
            switch (section) {
                case EntriesSection s -> s.entries().forEach(e -> {
                    assertThat(e.title()).isIn(allowed);
                    if (e.dates() != null) {
                        assertThat(e.dates()).isIn(allowed);
                    }
                    if (e.subtitle() != null) {
                        assertThat(e.subtitle()).isIn(allowed);
                    }
                    assertThat(e.bullets()).allSatisfy(b -> assertThat(b).isIn(allowed));
                });
                case SkillsSection s -> assertThat(s.rows()).allSatisfy(r -> assertThat(r).isIn(allowed));
                case CvDocument.LinesSection s -> assertThat(s.lines()).allSatisfy(l -> assertThat(l).isIn(allowed));
            }
        }
    }

    @Test
    void sectionsComeInTheStandardOrderAndBulletsKeepTheirRank() {
        CvDocument document = CvComposer.compose(profile, List.of(E2, E1, P3, P1, S2, S1, AW), null);

        assertThat(document.sections()).extracting(CvDocument.CvSection::title)
                .containsExactly("Education", "Experience", "Projects", "Skills", "Awards");
        EntriesSection experience = (EntriesSection) document.sections().get(1);
        assertThat(experience.entries().getFirst().bullets()).containsExactly(
                profile.bullet(E2).orElseThrow().text(), profile.bullet(E1).orElseThrow().text());
        // Projects follow the header's group order (FitCrew before Raytracer), not the rank.
        EntriesSection projects = (EntriesSection) document.sections().get(2);
        assertThat(projects.entries()).extracting(CvDocument.Entry::title).containsExactly("FitCrew", "Raytracer");
        // Skill rows keep the user's order.
        SkillsSection skills = (SkillsSection) document.sections().get(3);
        assertThat(skills.rows().getFirst()).startsWith("Languages: Java");
        // The skill row already uses "Languages:", so the spoken languages get their own label.
        assertThat(skills.rows().getLast()).isEqualTo("Spoken languages: Arabic (native), English (fluent)");
        assertThat(document.bulletIds()).containsExactly(E2, E1, P3, P1, S2, S1, AW);
        assertThat(document.headline()).isNull();
    }

    @Test
    void unknownAndUnconfirmedIdsAreSkippedNeverPrinted() {
        CvDocument document = CvComposer.compose(profile, List.of(E1, DRAFT, UUID.randomUUID(), E1), null);
        assertThat(document.bulletIds()).containsExactly(E1);
        assertThat(CvComposer.plainText(document)).doesNotContain("Google");
    }

    @Test
    void contactsPrintWithoutTheSchemeAndLinkWithIt() {
        CvDocument document = CvComposer.compose(profile, List.of(E1), null);
        assertThat(document.contacts()).extracting(CvDocument.Contact::text)
                .containsExactly("jane@example.com", "+20 100 000 0000", "Cairo, Egypt", "github.com/janedoe");
        assertThat(document.contacts()).extracting(CvDocument.Contact::url)
                .containsExactly("mailto:jane@example.com", "tel:+201000000000", null, "https://github.com/janedoe");
    }

    @Test
    void plainTextHasUpperCaseHeadingsOnTheirOwnLines() {
        String text = CvComposer.plainText(CvComposer.compose(profile, List.of(E1, S1), null));
        assertThat(text).contains("\nEXPERIENCE\n", "\nSKILLS\n", "\nEDUCATION\n", "jane@example.com");
    }
}
