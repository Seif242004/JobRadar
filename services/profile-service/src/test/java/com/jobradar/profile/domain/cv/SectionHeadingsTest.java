package com.jobradar.profile.domain.cv;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.profile.domain.BulletSection;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SectionHeadingsTest {

    @ParameterizedTest
    @CsvSource({
        "EXPERIENCE, EXPERIENCE",
        "Work Experience:, EXPERIENCE",
        "Professional experience, EXPERIENCE",
        "E X P E R I E N C E, EXPERIENCE",
        "Expérience professionnelle, EXPERIENCE",
        "Berufserfahrung, EXPERIENCE",
        "الخبرات, EXPERIENCE",
        "Projects, PROJECT",
        "PERSONAL PROJECTS, PROJECT",
        "Projets, PROJECT",
        "Education, EDUCATION",
        "Formación, EDUCATION",
        "Technical Skills, SKILL",
        "Skills & Tools, SKILL",
        "Compétences, SKILL",
        "المهارات, SKILL",
        "Honors and Awards, AWARD",
        "Certifications, AWARD",
        "Volunteering, OTHER",
        "Summer Training, EXPERIENCE",
        "Internships & Training, EXPERIENCE",
        "Graduation Project, PROJECT",
        "Educational Background, EDUCATION",
        "Computer Skills, SKILL",
        "Courses & Certifications, AWARD",
        "Training Courses, OTHER"
    })
    void recognisesSectionsInManySpellings(String line, BulletSection expected) {
        assertThat(SectionHeadings.match(line)).contains(new HeadingKind.Section(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Summary", "ABOUT ME", "Interests"})
    void proseSectionsAreSkipped(String line) {
        assertThat(SectionHeadings.match(line)).contains(new HeadingKind.Skip());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Languages", "Langues"})
    void languagesHaveTheirOwnKind(String line) {
        assertThat(SectionHeadings.match(line)).contains(new HeadingKind.Languages());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Experience building distributed systems at scale",
        "Built projects with Spring Boot",
        "Acme Corp — Backend Intern"
    })
    void ordinaryLinesAreNotHeadings(String line) {
        assertThat(SectionHeadings.match(line)).isEmpty();
    }
}
