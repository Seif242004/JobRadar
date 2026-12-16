package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.RemotePolicy;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PastedTextTests {

    @Test
    void readsLabelledLines() {
        String text = """
                Job Title: Backend Engineer
                Company: Paymob
                Location: Nasr City, Cairo
                Deadline: 2026-12-31
                Apply: https://paymob.com/careers/backend.
                """;

        PastedText.Parsed parsed = PastedText.parse(text, null, null, null).orElseThrow();

        assertThat(parsed.title()).isEqualTo("Backend Engineer");
        assertThat(parsed.companyName()).isEqualTo("Paymob");
        assertThat(parsed.location()).isEqualTo("Nasr City, Cairo");
        assertThat(parsed.deadline()).isEqualTo(Instant.parse("2026-12-31T00:00:00Z"));
        assertThat(parsed.applyUrl()).isEqualTo("https://paymob.com/careers/backend");
    }

    @Test
    void readsAHiringLineAndAKnownPlace() {
        String text = """
                Hello everyone,
                We're hiring: Junior Flutter Developer
                Work from our office in Maadi. Send your CV to jobs@acme.com
                """;

        PastedText.Parsed parsed = PastedText.parse(text, null, null, null).orElseThrow();

        assertThat(parsed.title()).isEqualTo("Junior Flutter Developer");
        assertThat(parsed.location()).isEqualTo("Maadi");
        assertThat(parsed.companyName()).isNull();
    }

    @Test
    void readsArabicPosts() {
        String text = """
                مطلوب محاسب
                الشركة: شركة النيل
                مكان العمل: القاهرة
                """;

        PastedText.Parsed parsed = PastedText.parse(text, null, null, null).orElseThrow();

        assertThat(parsed.title()).isEqualTo("محاسب");
        assertThat(parsed.companyName()).isEqualTo("شركة النيل");
        assertThat(parsed.location()).isEqualTo("القاهرة");
    }

    @Test
    void whatTheUserTypedWinsOverWhatWasRead() {
        PastedText.Parsed parsed = PastedText.parse("Company: Other\nTitle: Other role\nhttps://other.com/job",
                "Instabug", "QA Engineer", "https://instabug.com/apply").orElseThrow();

        assertThat(parsed.title()).isEqualTo("QA Engineer");
        assertThat(parsed.companyName()).isEqualTo("Instabug");
        assertThat(parsed.applyUrl()).isEqualTo("https://instabug.com/apply");
    }

    @Test
    void fallsBackToTheFirstTitleLikeLineSkippingGreetingsAndLinks() {
        PastedText.Parsed parsed = PastedText.parse("Hi all\nhttps://acme.com/x\nData Analyst - Giza\nDetails below",
                null, null, null).orElseThrow();

        assertThat(parsed.title()).isEqualTo("Data Analyst - Giza");
        assertThat(parsed.location()).isEqualTo("Giza");
    }

    @Test
    void nothingToReadIsEmpty() {
        assertThat(PastedText.parse("  ", null, null, null)).isEmpty();
        assertThat(PastedText.parse("https://only-a-link.com/x", null, null, null)).isEmpty();
    }

    @Test
    void readsADeadlineInTheMiddleOfALine() {
        PastedText.Parsed parsed = PastedText.parse("""
                Junior Backend Engineer - Cairo, Egypt (Hybrid)
                Apply by email: careers@example.test with your CV. Deadline: 2027-01-31.
                """, null, null, null).orElseThrow();

        assertThat(parsed.deadline()).isEqualTo(Instant.parse("2027-01-31T00:00:00Z"));
    }

    @Test
    void readsTheWorkModelFromTheHeadlineOrAWorkTypeLine() {
        assertThat(PastedText.parse("Junior Backend Engineer - Cairo (Hybrid)\nJava, Spring", null,
                "Junior Backend Engineer", null).orElseThrow().remotePolicy()).isEqualTo(RemotePolicy.HYBRID);
        assertThat(PastedText.parse("QA Engineer\nWork type: Remote\nWe value on-site pairing too", null, null, null)
                .orElseThrow().remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
    }

    @Test
    void doesNotReadTheWorkModelFromTheBody() {
        assertThat(PastedText.parse("Data Analyst - Giza\nThis role is not remote.", null, null, null)
                .orElseThrow().remotePolicy()).isEqualTo(RemotePolicy.UNKNOWN);
    }

    @Test
    void readsTheCompanyFromACompanyAndPlaceLineUnderTheTitle() {
        PastedText.Parsed parsed = PastedText.parse("""
                Junior Backend Engineer (Hybrid)
                Acme Fintech - Cairo, Egypt
                We build payments in Java.""", null, null, null).orElseThrow();

        assertThat(parsed.companyName()).isEqualTo("Acme Fintech");
        assertThat(parsed.location()).isEqualTo("Cairo");
    }

    @Test
    void doesNotTakeADashInASentenceForACompany() {
        PastedText.Parsed parsed = PastedText.parse("""
                Backend Engineer
                Great team - lots of growth and learning""", null, null, null).orElseThrow();

        assertThat(parsed.companyName()).isNull();
    }

    @Test
    void aCompanyTypedIntoTheFormWins() {
        assertThat(PastedText.parse("Backend Engineer\nAcme · Remote", "Globex", null, null).orElseThrow()
                .companyName()).isEqualTo("Globex");
    }
}
