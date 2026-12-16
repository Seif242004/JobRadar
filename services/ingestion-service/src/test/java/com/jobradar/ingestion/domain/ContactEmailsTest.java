package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ContactEmailsTest {

    @Test
    void findsTheAddressesAPostingGivesApplicantsWithRecruitingOnesFirst() {
        String text = "Questions about the role? Write to Mona.Adel@Acme.io. "
                + "Send your CV to careers@acme.io with the subject Intern 2027.";
        assertThat(ContactEmails.inText(text)).containsExactly("careers@acme.io", "mona.adel@acme.io");
    }

    @Test
    void leavesOutNoReplySupportPlaceholdersAndFileNames() {
        String text = "noreply@acme.io support@acme.io name@example.com you@yourcompany.com logo@2x.png "
                + "privacy@acme.io hr@acme.io";
        assertThat(ContactEmails.inText(text)).containsExactly("hr@acme.io");
    }

    @Test
    void readsMailtoLinksOnACareersPage() {
        String html = "<a href=\"mailto:Jobs@Acme.io?subject=Application\">Apply by email</a>"
                + "<a href=\"mailto:press@acme.io\">Press</a><p>Or write to talent&#64;acme.io</p>";
        assertThat(ContactEmails.inHtml(html)).containsExactly("jobs@acme.io");
    }

    @Test
    void keepsAtMostFiveAndNothingFromEmptyText() {
        String many = "a1@x.io a2@x.io a3@x.io a4@x.io a5@x.io a6@x.io";
        assertThat(ContactEmails.inText(many)).hasSize(ContactEmails.MAX);
        assertThat(ContactEmails.inText(null)).isEmpty();
        assertThat(ContactEmails.inHtml(" ")).isEmpty();
    }

    @Test
    void readsArabicPostingsToo() {
        assertThat(ContactEmails.inText("للتقديم أرسل السيرة الذاتية إلى hiring@nilewave.com.eg"))
                .containsExactly("hiring@nilewave.com.eg");
    }
}
