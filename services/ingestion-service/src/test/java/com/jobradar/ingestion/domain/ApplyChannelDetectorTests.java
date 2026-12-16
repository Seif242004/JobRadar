package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplyChannel;
import org.junit.jupiter.api.Test;

class ApplyChannelDetectorTests {

    // --- Text rules, ported from v1's ApplyMethodDetectorTests

    @Test
    void findsGoogleFormAndPrefersItOverEmail() {
        assertThat(ApplyChannelDetector.fromText("Apply here https://forms.gle/AbC123 or send your CV to hr@acme.com"))
                .contains(new ApplyChannelDetector.TextMethod(ApplyChannel.GOOGLE_FORM, "https://forms.gle/AbC123"));
    }

    @Test
    void findsDocsFormsLink() {
        assertThat(ApplyChannelDetector.fromText("Fill https://docs.google.com/forms/d/e/1FAIpQLS/viewform to apply"))
                .get().extracting(ApplyChannelDetector.TextMethod::channel).isEqualTo(ApplyChannel.GOOGLE_FORM);
    }

    @Test
    void findsEmailNextToApplicationCue() {
        assertThat(ApplyChannelDetector.fromText("Interested? Send your CV to Careers@acme.com with the subject Backend."))
                .contains(new ApplyChannelDetector.TextMethod(ApplyChannel.EMAIL, "careers@acme.com"));
    }

    @Test
    void ignoresNoReplyAndAddressesWithoutCue() {
        assertThat(ApplyChannelDetector.fromText("Please apply on our site. Do not write to noreply@acme.com")).isEmpty();
        assertThat(ApplyChannelDetector.fromText(
                        "Office: 12 Nile St. ".repeat(10) + "owner@acme.com " + "Lorem ipsum ".repeat(20)))
                .isEmpty();
    }

    @Test
    void nothingForBlankText() {
        assertThat(ApplyChannelDetector.fromText(null)).isEmpty();
        assertThat(ApplyChannelDetector.fromText("  ")).isEmpty();
    }

    // --- Channel decision

    @Test
    void anAtsHostIsAnAtsForm() {
        ApplyTarget target = ApplyChannelDetector.detect(null, "https://jobs.lever.co/Bosta/123/apply", null);

        assertThat(target.channel()).isEqualTo(ApplyChannel.ATS);
        assertThat(target.applyUrl()).isEqualTo("https://jobs.lever.co/Bosta/123/apply");
    }

    @Test
    void aSourceAtsHintCoversAtsFormsOnCompanyDomains() {
        assertThat(ApplyChannelDetector.detect(ApplyChannel.ATS, "https://careers.acme.com/jobs/1", null).channel())
                .isEqualTo(ApplyChannel.ATS);
        assertThat(ApplyChannelDetector.detect(null, "https://careers.acme.com/jobs/1", null).channel())
                .isEqualTo(ApplyChannel.WEB);
    }

    @Test
    void aMailtoOrBareAddressIsEmail() {
        ApplyTarget mailto = ApplyChannelDetector.detect(null, "mailto:Jobs@Acme.com?subject=CV", null);
        ApplyTarget bare = ApplyChannelDetector.detect(null, "jobs@acme.com", null);

        assertThat(mailto.channel()).isEqualTo(ApplyChannel.EMAIL);
        assertThat(mailto.applyEmail()).isEqualTo("jobs@acme.com");
        assertThat(mailto.applyUrl()).isNull();
        assertThat(bare.applyEmail()).isEqualTo("jobs@acme.com");
    }

    @Test
    void aGoogleFormUrlIsAGoogleForm() {
        assertThat(ApplyChannelDetector.detect(null, "https://forms.gle/XyZ987", null).channel())
                .isEqualTo(ApplyChannel.GOOGLE_FORM);
    }

    @Test
    void onAGenericPageAFormInTheTextWinsAndThePageIsKeptAsTheSource() {
        ApplyTarget target = ApplyChannelDetector.detect(ApplyChannel.WEB, "https://www.linkedin.com/jobs/view/1",
                "Apply through https://forms.gle/AbC123 by Friday");

        assertThat(target.channel()).isEqualTo(ApplyChannel.GOOGLE_FORM);
        assertThat(target.applyUrl()).isEqualTo("https://forms.gle/AbC123");
        assertThat(target.sourceUrl()).isEqualTo("https://www.linkedin.com/jobs/view/1");
    }

    @Test
    void onAGenericPageAnAddressWithACueMakesItAnEmailPosting() {
        ApplyTarget target = ApplyChannelDetector.detect(null, "https://acme.com/careers/backend",
                "Send your CV to hiring@acme.com");

        assertThat(target.channel()).isEqualTo(ApplyChannel.EMAIL);
        assertThat(target.applyEmail()).isEqualTo("hiring@acme.com");
        assertThat(target.applyUrl()).isEqualTo("https://acme.com/careers/backend");
    }

    @Test
    void theTextNeverOverridesAnAtsLinkButItsAddressIsKept() {
        ApplyTarget target = ApplyChannelDetector.detect(ApplyChannel.ATS,
                "https://job-boards.greenhouse.io/gitlab/jobs/1", "Questions? Email recruiting@gitlab.com");

        assertThat(target.channel()).isEqualTo(ApplyChannel.ATS);
        assertThat(target.applyEmail()).isEqualTo("recruiting@gitlab.com");
    }

    @Test
    void nothingKnownIsUnknown() {
        assertThat(ApplyChannelDetector.detect(null, null, "Great job, apply today").channel())
                .isEqualTo(ApplyChannel.UNKNOWN);
    }
}
