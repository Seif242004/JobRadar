package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.matching.Fixtures;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TitleRankTest {

    private static final String LONG = "You will work with the team in Cairo. ".repeat(30);
    private static final MatchingPreferences ANY_FIELD = new MatchingPreferences(List.of(), List.of("INTERN", "JUNIOR"),
            List.of("Cairo"), List.of(), List.of(), 30, List.of(), List.of(), 2, "Africa/Cairo",
            List.of("TECH", "FINANCE", "BUSINESS", "MECHATRONICS"));

    private static boolean shown(String title) {
        return EligibilityFilter.check(Fixtures.posting(title, "Cairo, Egypt", null, LONG), ANY_FIELD, Fixtures.NOW)
                .eligible();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Tax Associate", "Risk & Assurance - Associate", "Controls Engineer I", "L1 Technical Support",
            "Junior Account Manager", "Product Manager Intern", "Project Manager Trainee", "Intern - Office of the CFO",
            "Junior Accountant - Head Office"})
    void aBeginnerSeesTitlesThatStartACareer(String title) {
        assertThat(shown(title)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Senior Associate, Tax", "Associate Director, Finance", "Associate Manager", "Account Manager",
            "Graduate Recruitment Manager", "Internship Program Manager", "Controls Engineer II", "Staff Engineer",
            "Team Leader - Customer Care", "Maintenance Supervisor", "Accountant", "AI Trainer - Finance"})
    void andNotTheOnesThatDoNot(String title) {
        assertThat(shown(title)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Staff Accountant", "Lead Generation Specialist"})
    void aWordOfRankThatNamesNoRankIsIgnored(String title) {
        assertThat(PostingFacets.seniority(title.toLowerCase(), "", null, "FULL_TIME")).isEqualTo("UNKNOWN");
    }
}
