package com.jobradar.application.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplyChannel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** MailTarget, ApplyRoute and EmailComposer: where an application goes and what it says. */
class RoutingAndComposingTest {

    @Test
    void readsPlainAddressesAndMailtoLinks() {
        assertThat(MailTarget.parse("jobs@acme.example")).contains("jobs@acme.example");
        assertThat(MailTarget.parse(" mailto:jobs@acme.example?subject=Hi ")).contains("jobs@acme.example");
        assertThat(MailTarget.parse("MAILTO:hr@acme.co.eg")).contains("hr@acme.co.eg");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not an email", "a@b", "jobs@acme.example, ceo@acme.example",
            "Jobs <jobs@acme.example>", "jobs@acme.example\r\nBcc: x@evil.example", "https://acme.example/apply"})
    void refusesAnythingButOnePlainAddress(String value) {
        assertThat(MailTarget.parse(value)).isEmpty();
    }

    @Test
    void anEmailPostingIsRoutedToItsAddress() {
        PostingFacts posting = Samples.emailPosting();

        assertThat(ApplyRoute.of(posting, null)).contains(new ApplyRoute(ApplyChannel.EMAIL, "jobs@acme.example"));
    }

    @Test
    void aMailtoApplyLinkCountsAsAnAddress() {
        PostingFacts posting = new PostingFacts(UUID.randomUUID(), "t", "c", "s", ApplyChannel.EMAIL,
                "mailto:cv@acme.example", null, null);

        assertThat(ApplyRoute.of(posting, null)).contains(new ApplyRoute(ApplyChannel.EMAIL, "cv@acme.example"));
    }

    @Test
    void anEmailPostingWithoutAnAddressFallsBackToItsLinkUnlessEmailWasAskedFor() {
        PostingFacts posting = new PostingFacts(UUID.randomUUID(), "t", "c", "s", ApplyChannel.EMAIL,
                "https://acme.example/apply", null, null);

        assertThat(ApplyRoute.of(posting, null))
                .contains(new ApplyRoute(ApplyChannel.UNKNOWN, "https://acme.example/apply"));
        assertThat(ApplyRoute.of(posting, ApplyChannel.EMAIL)).isEmpty();
    }

    @Test
    void otherChannelsAreApplyAssistLinks() {
        PostingFacts posting = new PostingFacts(UUID.randomUUID(), "t", "c", "s", ApplyChannel.ATS,
                "https://boards.greenhouse.io/acme/1", null, null);

        assertThat(ApplyRoute.of(posting, null))
                .contains(new ApplyRoute(ApplyChannel.ATS, "https://boards.greenhouse.io/acme/1"));
    }

    @Test
    void theDefaultBodyNamesThePositionAndSignsWithTheUser() {
        String body = EmailComposer.defaultBody("Backend Engineer", "Acme", "Seif Tamer", "seif@example.com");

        assertThat(body).contains("apply for the Backend Engineer at Acme position")
                .contains("My CV is attached").endsWith("Seif Tamer\nseif@example.com\n");
        assertThat(EmailComposer.defaultBody("Backend Engineer", null, null, null))
                .contains("the Backend Engineer position").endsWith("Best regards,\n");
    }

    @Test
    void composesTheReviewedNoteWithTheCvAndATraceHeader() {
        Application application = Samples.emailApplication();
        byte[] pdf = {1, 2, 3};

        OutgoingEmail email = EmailComposer.compose(application, "Seif Tamer", "seif@example.com", pdf);

        assertThat(email.to()).isEqualTo("jobs@acme.example");
        assertThat(email.from()).isEqualTo("seif@example.com");
        assertThat(email.subject()).isEqualTo("Application: Backend Engineer - Seif Tamer");
        assertThat(email.body()).isEqualTo("Dear team, please find my CV attached.");
        assertThat(email.attachmentName()).isEqualTo("Seif_Tamer_CV.pdf");
        assertThat(email.attachment()).isEqualTo(pdf);
        assertThat(email.headers()).containsEntry(EmailComposer.APPLICATION_ID_HEADER, application.id().toString());
    }

    @Test
    void aPostingTitleCannotInjectHeaders() {
        PostingFacts posting = new PostingFacts(UUID.randomUUID(), "Engineer\r\nBcc: spy@evil.example", "Acme",
                "s", ApplyChannel.EMAIL, null, "jobs@acme.example", null);
        Application application = Application.propose(Samples.USER, posting, UUID.randomUUID(), ApplyChannel.EMAIL,
                "jobs@acme.example", null, ProposedBy.USER, Samples.NOW);

        OutgoingEmail email = EmailComposer.compose(application, null, "not-an-address", new byte[] {1});

        assertThat(email.subject()).isEqualTo("Application: Engineer Bcc: spy@evil.example").doesNotContain("\n");
        assertThat(email.from()).as("an invalid profile address is dropped, not sent").isNull();
        assertThat(email.attachmentName()).isEqualTo("CV.pdf");
    }
}
