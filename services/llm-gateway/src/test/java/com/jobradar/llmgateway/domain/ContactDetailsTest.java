package com.jobradar.llmgateway.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Invented people and numbers only. */
class ContactDetailsTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "nour.adel@example.com", "mailto:nour+cv@mail.example.co.uk", "NOUR_ADEL@EXAMPLE.ORG",
        "+20 100 000 0000", "+201000000000", "+20-100-000-0000", "(+20) 100 000 0000", "00201000000000", "0020 100 000 0000",
        "01000000000", "0100 000 0000", "011 0000 0000", "+971 50 000 0000", "+1 (555) 010-0000", "٠١٠٠٠٠٠٠٠٠٠",
        "https://www.linkedin.com/in/nour-adel-000", "linkedin.com/in/nour-adel", "eg.linkedin.com/in/nour-adel",
        "github.com/nour-adel", "https://github.com/nour-adel/shop?tab=readme", "nour-adel.github.io/cv"})
    void takesOutContactDetails(String detail) {
        assertThat(ContactDetails.hide(detail)).isEqualTo(ContactDetails.HIDDEN);
        assertThat(ContactDetails.hide("Reach me at " + detail + " any day"))
                .isEqualTo("Reach me at " + ContactDetails.HIDDEN + " any day");
        assertThat(ContactDetails.hide("Contact: " + detail + ", Cairo")).doesNotContain(detail).endsWith(", Cairo");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Cut load time by 40% for 1200000 rows in 2024", "2022 - 2025", "Jan 2023 - Mar 2024, 3 teams", "GPA 3.45/4.0",
        "Handled 10,000+ orders and 1,500 users a day", "Salary 15,000 - 25,000 EGP", "Node.js, ASP.NET, C++ and CI/CD",
        "Used GitHub Actions and GitLab CI", "posted 2026-12-29T10:00:00+02:00", "id 0193e0a0-0000-7000-8000-0000000000b1",
        "[b1] [s2-3] (e1-2)", "/postings/01000000000", "ref REQ-01000000000", "Unity @ GUC", "C# 12.0, .NET 8.0.100",
        "https://jobs.example.com/apply/123", ""})
    void leavesTheRestOfACvAlone(String text) {
        assertThat(ContactDetails.hide(text)).isEqualTo(text);
    }

    @Test
    void takesOutSeveralAndAcceptsNull() {
        assertThat(ContactDetails.hide("a@example.com | +20 100 000 0000 | github.com/a | Cairo"))
                .isEqualTo("[contact hidden] | [contact hidden] | [contact hidden] | Cairo");
        assertThat(ContactDetails.hide(null)).isNull();
    }

    @Test
    void aLongTextWithoutDetailsStaysQuick() {
        String posting = "We build things 12 34 56 78 a.b.c/d ".repeat(2_000);
        long started = System.nanoTime();
        assertThat(ContactDetails.hide(posting)).isEqualTo(posting);
        assertThat(System.nanoTime() - started).isLessThan(2_000_000_000L);
    }
}
