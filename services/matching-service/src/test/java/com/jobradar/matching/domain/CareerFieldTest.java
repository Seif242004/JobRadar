package com.jobradar.matching.domain;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Who is shown which title. The titles are ones that employers in Egypt had open on 2026-12-27. */
class CareerFieldTest {

    /** Whether a person who looks in {@code fields} (nothing: an account from before fields existed) is shown the title. */
    private static boolean shown(String title, String... fields) {
        MatchingPreferences user = new MatchingPreferences(List.of(), List.of(), List.of(), List.of(), List.of(), 21,
                List.of(), List.of(), 2, null, List.of(fields));
        PostingSnapshot posting = new PostingSnapshot(UUID.randomUUID(), title, "Acme", "Cairo, Egypt", null, null, null,
                "Text.", 5, "careers", 0.9, null, NOW, NOW, null);
        return EligibilityFilter.check(posting, user, NOW).eligible();
    }

    private static String fieldsShown(String title) {
        return Arrays.stream(CareerField.values()).filter(f -> shown(title, f.name())).map(Enum::name)
                .collect(Collectors.joining(" "));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Software Engineering Intern                                     | TECH
            Junior Data Engineer                                            | TECH
            Fullstack Engineer                                              | TECH
            SAP SD Consultant                                               | TECH
            Associate Consultant                                            | BUSINESS
            HR Operations Work Experience Programme                         | BUSINESS
            Vendor Manager, Hardlines                                       | BUSINESS
            Oracle Fusion Financial Consultant                              | FINANCE
            Cyber Risk Associate                                            | TECH
            Risk & Assurance - Graduate Program                             | FINANCE
            Portfolio & Program Management - Agile Practitioner             | TECH
            IT Asset Management                                             | TECH
            SAP Plant Maintenance Consultant                                | TECH
            Mid-Level Backend Java Engineer - Banking Sector                | TECH
            HR Manager (manufacturing - chemicals)                          | BUSINESS
            Budget and Cost Controller (manufacturing or industrial)        | FINANCE
            Solar Sales Representative                                      | BUSINESS
            Electrical Design Engineer - Consultant                         | MECHATRONICS
            Commissioning Technician (Electrical)                           | MECHATRONICS
            Disaster Recovery Automation Manager                            | TECH
            Applied ML Engineer, Agents & Automation                        | TECH
            Application Engineer - Low Voltage Switchgear                   | MECHATRONICS
            Automation Anywhere (RPA) Developer                             | TECH
            QA Automation Engineer                                          | TECH
            Junior Accountant                                               | FINANCE
            Accounts Receivable Accountant                                  | FINANCE
            محاسب                                                           | FINANCE
            Internal Audit Intern                                           | FINANCE
            Financial Analyst                                               | FINANCE
            Financial Crime Analyst - Graduate Program (German Speaker)     | FINANCE
            Tax Associate                                                   | FINANCE
            Investment Banking Summer Analyst                               | FINANCE
            Marketing Winter Internship                                     | BUSINESS
            E-commerce Winter Internship                                    | BUSINESS
            HR Intern                                                       | BUSINESS
            Visiting Junior Associate or Visiting Associate, Internship     | BUSINESS
            Supply Chain Planner                                            | BUSINESS
            Business Analyst                                                | TECH BUSINESS
            Product Owner                                                   | TECH BUSINESS
            Aspire Internship - Electrical Engineering                      | MECHATRONICS
            Automation Engineer                                             | MECHATRONICS
            Mechanical Design Engineer                                      | MECHATRONICS
            Maintenance Engineer                                            | MECHATRONICS
            Process Engineer Manufacturing - 0 to 3 years of experience     | MECHATRONICS
            Multimodality Field Service Engineer                            | MECHATRONICS
            Embedded Software Engineer                                      | TECH MECHATRONICS
            Graduate Program 2027                                           | TECH FINANCE BUSINESS MECHATRONICS
            Summer Internship                                               | TECH FINANCE BUSINESS MECHATRONICS
            """)
    void aTitleIsShownToThePeopleOfItsFields(String title, String fields) {
        assertThat(fieldsShown(title)).isEqualTo(fields);
    }

    @ParameterizedTest
    @CsvSource({"Call Center Agent", "Telesales Representative", "Data Entry Clerk", "Real Estate Sales Consultant", "Receptionist", "Driver", "Production Pharmacist",
            "Accounting Teacher", "Banking Legal Services Analyst"})
    void someJobsAreShownToNobody(String title) {
        assertThat(shown(title, "TECH", "FINANCE", "BUSINESS", "MECHATRONICS")).isFalse();
    }

    @Test
    void anAccountWithoutAFieldLooksForTech() {
        assertThat(shown("Backend Developer")).isTrue();
        assertThat(shown("Junior Accountant")).isFalse();
        assertThat(shown("Mechanical Design Engineer")).isFalse();
        assertThat(shown("Backend Developer", "SOMETHING_NEW")).isTrue();
    }

    @Test
    void severalFieldsShowTheJobsOfEach() {
        assertThat(shown("Junior Accountant", "TECH", "FINANCE")).isTrue();
        assertThat(shown("Backend Developer", "TECH", "FINANCE")).isTrue();
        assertThat(shown("HR Intern", "TECH", "FINANCE")).isFalse();
        assertThat(CareerField.of("embedded software engineer")).isEqualTo(Set.of(CareerField.TECH, CareerField.MECHATRONICS));
    }
}
