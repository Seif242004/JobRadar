package com.jobradar.tailoring.domain.selection;

import static com.jobradar.tailoring.Fixtures.bullet;
import static com.jobradar.tailoring.Fixtures.id;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.ats.AtsScorer;
import com.jobradar.tailoring.domain.ats.PostingKeywords;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Tailoring outside tech: an invented CV and job for each field, where the lines the job asks for must come first. */
class FieldTailoringTest {

    private final SkillDictionary skills = Fixtures.skills();
    private final DeterministicSelector selector = new DeterministicSelector(skills, new BulletBalancer(CvShape.defaults()));

    /** A CV of experience lines in the order given; all of the same priority, so only the job decides. */
    private static Profile cv(String... lines) {
        List<ProfileBullet> bullets = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            bullets.add(bullet(id("f" + i), BulletSection.EXPERIENCE, Fixtures.ACME, lines[i], List.of(), 3, i));
        }
        return new Profile(Fixtures.USER, Fixtures.header(), bullets, List.of(), List.of());
    }

    static Stream<Arguments> fields() {
        return Stream.of(
                Arguments.of("Junior Accountant",
                        "Post journal entries, handle accounts payable and prepare monthly financial statements under IFRS. "
                                + "Experience with QuickBooks is a plus.",
                        List.of("IFRS", "Journal Entries", "Accounts Payable", "Financial Statements", "QuickBooks"),
                        cv("Organised a career fair for 300 students",
                                "Taught an Excel course to first-year students",
                                "Posted journal entries and reconciled accounts payable for 3 clients in QuickBooks",
                                "Drafted financial statements under IFRS with a senior accountant"),
                        List.of("f2", "f3")),
                Arguments.of("Marketing Specialist",
                        "Plan Google Ads and social media campaigns, follow SEO rankings in Google Analytics and do market research.",
                        List.of("Google Ads", "SEO", "Google Analytics", "Market Research"),
                        cv("Counted stock in a warehouse every month",
                                "Ran Google Ads for a student club and read the results in Google Analytics",
                                "Volunteered at a blood donation campaign",
                                "Did market research with 200 respondents and wrote SEO articles"),
                        List.of("f1", "f3")),
                Arguments.of("Automation Engineer",
                        "Program PLC and SCADA systems in TIA Portal, connect drives over Profinet and commission the line. "
                                + "AutoCAD is a plus.",
                        List.of("PLC", "SCADA", "TIA Portal", "Profinet", "AutoCAD"),
                        cv("Wrote a personal blog in Python",
                                "Programmed a Siemens PLC in TIA Portal for a bottling line",
                                "Tutored calculus",
                                "Drew the wiring in AutoCAD and built a SCADA screen"),
                        List.of("f1", "f3")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fields")
    void theLinesTheJobAsksForComeFirst(String title, String description, List<String> asked, Profile profile, List<String> first) {
        PostingKeywords keywords = new AtsScorer(skills).keywords(title, description);

        assertThat(keywords.texts()).containsAll(asked);
        assertThat(selector.rank(profile, keywords, Optional.empty(), 2026).subList(0, 2))
                .containsExactlyInAnyOrder(id(first.get(0)), id(first.get(1)));
    }

    @Test
    void wordsOfOfficeLifeAreNotSkillsOfATechJob() {
        // "We control costs", "take part in planning" and "a plus" name no skill.
        assertThat(skills.findIn("We control costs, take part in planning and offer a plus for remote work")).isEmpty();
    }
}
