package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PostingFacetsTest {

    private static PostingFacets facets(String title, String description, String location, String level, String jobType) {
        return PostingFacets.of(new PostingSnapshot(UUID.randomUUID(), title, "Acme", location, "UNKNOWN", level, jobType,
                description, description == null ? 0 : description.length(), "test", 0.9, null, null,
                Instant.parse("2026-12-16T08:00:00Z"), null));
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
        "'Working Student Software Engineering (m/f/d)', WORKING_STUDENT",
        "'Werkstudent Backend Entwicklung', WORKING_STUDENT",
        "'Software Engineering Intern - Summer 2027', INTERNSHIP",
        "'Graduate Programme 2027: Technology', GRADUATE_PROGRAM",
        "'Management Trainee', GRADUATE_PROGRAM",
        "'Part-time Frontend Developer', PART_TIME",
        "'Freelance Flutter Developer', CONTRACT",
        "'Backend Engineer', FULL_TIME",
    })
    void readsTheKindOfJobFromTheTitle(String title, String kind) {
        assertThat(facets(title, "", null, null, null).kind()).isEqualTo(kind);
    }

    @Test
    void theTextCanMakeAPlainTitleAWorkingStudentRole() {
        var f = facets("Software Developer", "This is a working student position for 20 hours a week.", null, null, null);
        assertThat(f.kind()).isEqualTo("WORKING_STUDENT");
        assertThat(f.seniority()).isEqualTo("STUDENT");
        assertThat(f.forStudents()).isTrue();
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
        "'Senior Backend Engineer', SENIOR",
        "'Lead Data Engineer', LEAD",
        "'Software Engineer II', MID",
        "'Junior Java Developer', JUNIOR",
        "'Entry-Level Software Engineer', ENTRY",
        "'Graduate Software Engineer', ENTRY",
        "'Backend Intern', STUDENT",
    })
    void readsTheSeniorityFromTheTitle(String title, String seniority) {
        assertThat(facets(title, "", null, null, null).seniority()).isEqualTo(seniority);
    }

    @Test
    void fallsBackToTheYearsTheTextAsksFor() {
        assertThat(facets("Backend Engineer", "You have 5+ years of experience with Java.", null, null, null).seniority())
                .isEqualTo("SENIOR");
        assertThat(facets("Backend Engineer", "Requirements: 1+ years of experience.", null, null, null).seniority())
                .isEqualTo("ENTRY");
        assertThat(facets("Backend Engineer", "Build services.", null, null, null).seniority()).isEqualTo("UNKNOWN");
    }

    @Test
    void marksPostingsOpenToStudents() {
        assertThat(facets("Backend Engineer", "Open to final-year students graduating in 2027.", null, null, null)
                .forStudents()).isTrue();
        assertThat(facets("Backend Engineer", "Ship features.", null, null, null).forStudents()).isFalse();
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
        "'Data Engineer', DATA_AI",
        "'Machine Learning Engineer', DATA_AI",
        "'Security Engineer', SECURITY",
        "'QA Automation Engineer', QA",
        "'DevOps Engineer', INFRA",
        "'Product Designer', DESIGN",
        "'Product Manager', PRODUCT",
        "'Backend Developer', SOFTWARE",
        "'Marketing Specialist', BUSINESS",
        "'Office Assistant', OTHER",
    })
    void groupsTitlesIntoFields(String title, String field) {
        assertThat(facets(title, "", null, null, null).field()).isEqualTo(field);
    }

    @Test
    void findsAPublishedSalaryOnlyNextToWordsAboutPay() {
        assertThat(facets("Intern", "Monthly stipend: EGP 8,000 - 10,000 per month.", null, null, null).salary())
                .isEqualTo("EGP 8,000 - 10,000 per month");
        assertThat(facets("Engineer", "Salary range $90k – $120k a year", null, null, null).salary())
                .isEqualTo("$90k – $120k a year");
        // A currency figure that is not about pay (funding, revenue) is not a salary.
        assertThat(facets("Engineer", "We raised $20,000,000 last year from investors.", null, null, null).salary())
                .isNull();
        assertThat(facets("Engineer", "Competitive package.", null, null, null).salary()).isNull();
    }

    @ParameterizedTest(name = "{0} is in {1}")
    @CsvSource({
        "'Cairo, Egypt', Egypt",
        "'New Cairo', Egypt",
        "'Berlin, Germany', Germany",
        "'München', Germany",
        "'Dubai - United Arab Emirates', United Arab Emirates",
        "'Riyadh', Saudi Arabia",
        "'London, UK', United Kingdom",
    })
    void readsTheCountryFromTheLocation(String location, String country) {
        assertThat(facets("Engineer", "", location, null, null).country()).isEqualTo(country);
    }

    @Test
    void aRemoteLocationNamesNoCountry() {
        assertThat(facets("Engineer", "", "Remote", null, null).country()).isNull();
        assertThat(facets("Engineer", "", null, null, null).country()).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Technical Support Engineer                          | INFRA
            IT Specialist                                       | INFRA
            IT Business Development Trainee                     | BUSINESS
            Sales Engineer - Cairo                              | BUSINESS
            Internship - Marketing & Mobile Flutter Development | SOFTWARE
            SAP PP & QM Consultant                              | SOFTWARE
            Solutions Architect                                 | SOFTWARE
            Junior Merchandising Specialist                     | BUSINESS
            Administrative Assistant                            | BUSINESS
            Graphic Designer (Quality Control)                  | DESIGN
            Site Engineer - Layout & Finishing                  | OTHER
            Junior Planning Engineer                            | OTHER
            """)
    void officeItAndSiteRolesHaveTheirOwnField(String title, String field) {
        assertThat(PostingFacets.fieldOf(title)).isEqualTo(field);
    }
}
