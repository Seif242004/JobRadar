package com.jobradar.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.profile.domain.CvPreferenceInference.Stage;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CvPreferenceInferenceTest {

    private static final LocalDate DEC_2026 = LocalDate.of(2026, 12, 17);
    private static final LocalDate MAR_2027 = LocalDate.of(2027, 3, 1);

    @Test
    void aStudentWithJavaReactAndMlSkillsGetsThreeRolesAndStudentJobs() {
        var r = CvPreferenceInference.infer(
                List.of("Java, Spring Boot, Hibernate, PostgreSQL, Docker",
                        "React, TypeScript, Node.js, Express, MongoDB",
                        "PyTorch, LSTMs, CNNs, transfer learning"),
                List.of("German University in Cairo", "BSc Computer Engineering", "2022 - 2027"), DEC_2026);

        assertThat(r.stage()).isEqualTo(Stage.STUDENT);
        assertThat(r.graduationYear()).isEqualTo(2027);
        assertThat(r.roles()).containsExactlyInAnyOrder("Java Backend Developer", "Full-Stack Developer",
                "AI Engineer");
        assertThat(r.levels()).containsExactlyInAnyOrder(Level.INTERN, Level.JUNIOR);
        assertThat(r.jobTypes()).containsExactlyInAnyOrder(JobType.INTERNSHIP, JobType.WORKING_STUDENT,
                JobType.PART_TIME);
        assertThat(r.evidence().get("AI Engineer")).contains("pytorch");
    }

    @Test
    void expectedGraduationWordingCountsAsStudying() {
        var r = CvPreferenceInference.infer(List.of(), List.of("Computer Science, Expected June 2027"), DEC_2026);
        assertThat(r.stage()).isEqualTo(Stage.STUDENT);
        assertThat(r.graduationYear()).isEqualTo(2027);
    }

    @Test
    void presentInTheDatesCountsAsStudying() {
        var r = CvPreferenceInference.infer(List.of(), List.of("Cairo University", "Sep 2023 - Present"), DEC_2026);
        assertThat(r.stage()).isEqualTo(Stage.STUDENT);
    }

    @Test
    void graduatingThisYearAddsFullTimeRolesToo() {
        var r = CvPreferenceInference.infer(List.of(), List.of("2023 - 2027"), MAR_2027);
        assertThat(r.stage()).isEqualTo(Stage.STUDENT);
        assertThat(r.jobTypes()).contains(JobType.INTERNSHIP, JobType.FULL_TIME);
    }

    @Test
    void aRecentGraduateGetsJuniorFullTime() {
        var r = CvPreferenceInference.infer(List.of("Python, pandas, SQL, Tableau"), List.of("BSc, 2020 - 2024"),
                DEC_2026);
        assertThat(r.stage()).isEqualTo(Stage.GRADUATE);
        assertThat(r.levels()).containsExactly(Level.JUNIOR);
        assertThat(r.jobTypes()).containsExactly(JobType.FULL_TIME);
        assertThat(r.roles()).containsExactly("Data Analyst");
    }

    @Test
    void anOlderGraduateGetsMidAndSenior() {
        var r = CvPreferenceInference.infer(List.of(), List.of("2010 - 2014"), DEC_2026);
        assertThat(r.levels()).containsExactlyInAnyOrder(Level.MID, Level.SENIOR);
    }

    @Test
    void noEducationLeavesLevelsAndJobTypesOpen() {
        var r = CvPreferenceInference.infer(List.of("Java, Spring"), List.of(), DEC_2026);
        assertThat(r.stage()).isEqualTo(Stage.UNKNOWN);
        assertThat(r.levels()).isEmpty();
        assertThat(r.jobTypes()).isEmpty();
        assertThat(r.roles()).containsExactly("Java Backend Developer");
    }

    @Test
    void oneSkillIsNotEnoughForARole() {
        var r = CvPreferenceInference.infer(List.of("Used Docker once"), List.of(), DEC_2026);
        assertThat(r.roles()).isEmpty();
        assertThat(r.isEmpty()).isTrue();
    }

    @Test
    void skillsMatchWholeWordsOnly() {
        assertThat(CvPreferenceInference.mentions("javascript and typescript", "java")).isFalse();
        assertThat(CvPreferenceInference.mentions("c# and .net", "c#")).isTrue();
        assertThat(CvPreferenceInference.mentions("built with asp.net core", "asp.net")).isTrue();
        assertThat(CvPreferenceInference.mentions("springboard", "spring")).isFalse();
    }

    @Test
    void aSpringSemesterInEducationIsNotASkill() {
        var r = CvPreferenceInference.infer(List.of("Java"), List.of("Exchange semester, Spring 2025"), DEC_2026);
        assertThat(r.roles()).isEmpty();
    }

    @Test
    void neverMoreThanThreeRoles() {
        var r = CvPreferenceInference.infer(List.of(
                "Java Spring Hibernate", "React TypeScript", "PyTorch TensorFlow", "pandas SQL Tableau",
                "Flutter Dart", "Arduino embedded", "OpenGL GLSL"), List.of(), DEC_2026);
        assertThat(r.roles()).hasSize(3);
    }

    /** Invented CVs, one for each field, with the wording such CVs use. */
    @Test
    void aFinanceCvIsReadAsFinance() {
        var r = CvPreferenceInference.infer(
                List.of("Prepared journal entries and bank reconciliation for 3 clients under IFRS",
                        "Built a DCF valuation of a listed company", "Excel, SQL, Power BI, QuickBooks, financial modeling"),
                List.of("Cairo University", "BSc Accounting and Finance", "2022 - 2026"), DEC_2026);

        assertThat(r.fields()).containsExactly(CareerField.FINANCE);
        assertThat(r.roles()).containsExactly("Accountant", "Financial Analyst");
        // Graduated this year: a trainee programme fits as well as a job.
        assertThat(r.levels()).containsExactlyInAnyOrder(Level.INTERN, Level.JUNIOR);
        assertThat(r.jobTypes()).containsExactlyInAnyOrder(JobType.FULL_TIME, JobType.INTERNSHIP);
    }

    @Test
    void aBusinessCvIsReadAsBusiness() {
        var r = CvPreferenceInference.infer(
                List.of("Ran social media campaigns for a student club, 12k followers", "SEO, Google Ads, Canva, Excel",
                        "Market research with 200 respondents"),
                List.of("BSc Business Administration, Marketing major", "Expected 2027"), DEC_2026);

        assertThat(r.fields()).containsExactly(CareerField.BUSINESS);
        assertThat(r.roles()).containsExactly("Marketing Specialist");
    }

    @Test
    void aMechatronicsCvIsReadAsMechatronicsThoughItNamesPython() {
        var r = CvPreferenceInference.infer(
                List.of("Programmed a Siemens PLC with TIA Portal and an HMI for a bottling line",
                        "SolidWorks, AutoCAD, MATLAB, Simulink, Arduino, Python, C++"),
                List.of("German University in Cairo", "BSc Mechatronics Engineering", "2022 - 2027"), DEC_2026);

        assertThat(r.fields()).containsExactly(CareerField.MECHATRONICS);
        assertThat(r.roles()).containsExactlyInAnyOrder("Automation Engineer", "Mechatronics Engineer",
                "Mechanical Design Engineer");
    }

    @Test
    void aDegreeAloneSuggestsTheRolesOfItsField() {
        var r = CvPreferenceInference.infer(List.of("Microsoft Office"), List.of("Faculty of Commerce, Accounting, 2021 - 2025"),
                DEC_2026);

        assertThat(r.fields()).containsExactly(CareerField.FINANCE);
        assertThat(r.roles()).containsExactly("Financial Analyst", "Accountant");
    }

    @Test
    void aSoftwareCvStaysTechWhateverItsProjectsWereAbout() {
        var r = CvPreferenceInference.infer(
                List.of("Java, Spring Boot, Kafka, PostgreSQL", "Built an inventory management and sales forecasting service",
                        "Arduino, sensors"),
                List.of("BSc Computer Engineering", "2022 - 2027"), DEC_2026);

        assertThat(r.fields()).containsExactly(CareerField.TECH);
        assertThat(r.roles()).first().isEqualTo("Java Backend Developer");
    }

    @Test
    void aCvThatNamesNothingHasNoField() {
        assertThat(CvPreferenceInference.infer(List.of("Hard worker"), List.of(), DEC_2026).fields()).isEmpty();
    }
}
