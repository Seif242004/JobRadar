package com.jobradar.ingestion.domain;

import static com.jobradar.ingestion.support.Postings.DESCRIPTION;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TrustScorerTests {

    private final TrustScorer scorer = new TrustScorer(TrustWeights.defaults());

    private TrustAssessment assess(String company, String description, String applyUrl, String applyEmail) {
        return scorer.assess(new TrustScorer.Input(company, "Backend Engineer", description, applyUrl, applyEmail, Level.UNKNOWN));
    }

    private TrustAssessment assess(String description) {
        return assess("Instabug", description, "https://boards.greenhouse.io/instabug/jobs/1", null);
    }

    @Test
    void anOrdinaryPostingIsClean() {
        TrustAssessment trust = assess(DESCRIPTION);

        assertThat(trust.score()).isEqualTo(1.0);
        assertThat(trust.flags()).isEmpty();
        assertThat(trust.lowTrust()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "A refundable registration fee of 500 EGP is required before the interview.",
        "Candidates must pay a small fee for the training kit.",
        "يتم دفع رسوم تسجيل 300 جنيه قبل المقابلة",
        "Security deposit required on joining."
    })
    void payToApply(String text) {
        assertThat(assess(DESCRIPTION + " " + text).flags()).contains(TrustFlag.PAY_TO_APPLY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"There are no fees at any stage.", "التقديم بدون رسوم", "We never charge application fees."})
    void aStatedAbsenceOfFeesIsNotPayToApply(String text) {
        assertThat(assess(DESCRIPTION + " " + text).flags()).doesNotContain(TrustFlag.PAY_TO_APPLY);
    }

    @Test
    void mlm() {
        assertThat(assess(DESCRIPTION + " Join our network marketing team and enjoy unlimited income!").flags())
                .contains(TrustFlag.MLM);
        assertThat(assess(DESCRIPTION + " فرصة في التسويق الشبكي").flags()).contains(TrustFlag.MLM);
    }

    @Test
    void contactOnlyByWhatsappOrTelegram() {
        assertThat(assess("Instabug", DESCRIPTION + " Send your CV on WhatsApp 01000000000", null, null).flags())
                .contains(TrustFlag.CONTACT_ONLY_WHATSAPP_OR_TELEGRAM);
        assertThat(assess("Instabug", DESCRIPTION, "https://wa.me/201000000000", null).flags())
                .contains(TrustFlag.CONTACT_ONLY_WHATSAPP_OR_TELEGRAM);
        assertThat(assess("Instabug", DESCRIPTION + " تواصل تليجرام", null, null).flags())
                .contains(TrustFlag.CONTACT_ONLY_WHATSAPP_OR_TELEGRAM);
    }

    @Test
    void aMessengerMentionBesideAnotherWayToApplyIsFine() {
        assertThat(assess("Instabug", DESCRIPTION + " Questions on WhatsApp.", null, "jobs@instabug.com").flags())
                .doesNotContain(TrustFlag.CONTACT_ONLY_WHATSAPP_OR_TELEGRAM);
    }

    @Test
    void freeEmailDomainForANamedCompany() {
        assertThat(assess("Instabug", DESCRIPTION, null, "instabug.hr@gmail.com").flags())
                .contains(TrustFlag.FREE_EMAIL_DOMAIN_FOR_COMPANY);
        assertThat(assess("Instabug", DESCRIPTION, null, "hr@instabug.com").flags())
                .doesNotContain(TrustFlag.FREE_EMAIL_DOMAIN_FOR_COMPANY);
    }

    @Test
    void unrealisticPay() {
        assertThat(assess(DESCRIPTION + " No experience needed, earn $5,000 per month.").flags())
                .contains(TrustFlag.UNREALISTIC_PAY);
        assertThat(assess(DESCRIPTION + " Earn $300 a day from home.").flags()).contains(TrustFlag.UNREALISTIC_PAY);
        assertThat(scorer.assess(new TrustScorer.Input("Acme", "Marketing Intern", DESCRIPTION + " Salary 4000 USD monthly",
                        null, null, Level.INTERN)).flags())
                .contains(TrustFlag.UNREALISTIC_PAY);
    }

    @Test
    void anOrdinarySalaryIsNotUnrealistic() {
        assertThat(assess(DESCRIPTION + " Salary: 25,000 EGP per month.").flags()).doesNotContain(TrustFlag.UNREALISTIC_PAY);
        assertThat(assess(DESCRIPTION + " Compensation up to $120k per year.").flags()).doesNotContain(TrustFlag.UNREALISTIC_PAY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "Confidential", "شركة كبرى"})
    void noCompany(String company) {
        assertThat(assess(company, DESCRIPTION, "https://acme.com/jobs/1", null).flags()).contains(TrustFlag.NO_COMPANY);
    }

    @Test
    void noCompanyIsNotAlsoCountedAsAFreeEmail() {
        assertThat(assess(null, DESCRIPTION, null, "jobs@gmail.com").flags())
                .contains(TrustFlag.NO_COMPANY)
                .doesNotContain(TrustFlag.FREE_EMAIL_DOMAIN_FOR_COMPANY);
    }

    @Test
    void vagueDescription() {
        assertThat(assess("Great opportunity, apply now!").flags()).contains(TrustFlag.VAGUE_DESCRIPTION);
        // No description at all is not vague: many alerts and boards only give a title.
        assertThat(assess(null).flags()).doesNotContain(TrustFlag.VAGUE_DESCRIPTION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://bit.ly/3abcd", "http://41.33.12.7/apply", "https://xn--80ak6aa92e.com/jobs"})
    void suspiciousApplyUrl(String url) {
        assertThat(assess("Acme", DESCRIPTION, url, null).flags()).contains(TrustFlag.SUSPICIOUS_URL);
    }

    @Test
    void aShortLinkInTheTextIsSuspiciousToo() {
        assertThat(assess(DESCRIPTION + " Apply: bit.ly/apply-now").flags()).contains(TrustFlag.SUSPICIOUS_URL);
    }

    @Test
    void scoresBelowTheThresholdAreMarkedLowTrustButStillScored() {
        TrustAssessment trust = assess(null, "Pay registration fees on WhatsApp, earn $300 a day!", null, null);

        assertThat(trust.score()).isZero();
        assertThat(trust.lowTrust()).isTrue();
        assertThat(trust.flags()).contains(TrustFlag.PAY_TO_APPLY, TrustFlag.NO_COMPANY, TrustFlag.LOW_TRUST);
    }

    @Test
    void payToApplyAloneIsLowTrustEvenWhenItsScoreSitsExactlyOnTheThreshold() {
        // 1.0 - 0.6 = 0.40, which is not below the default 0.4 threshold: the rule must still mark it.
        TrustAssessment trust = assess(DESCRIPTION + " A refundable registration fee of 500 EGP is required.");

        assertThat(trust.score()).isEqualTo(0.4);
        assertThat(trust.flags()).containsExactly(TrustFlag.PAY_TO_APPLY, TrustFlag.LOW_TRUST);
        assertThat(trust.lowTrust()).isTrue();
    }

    @Test
    void payToApplyIsLowTrustWhateverItsConfiguredWeight() {
        TrustScorer lenient = new TrustScorer(new TrustWeights(Map.of(TrustFlag.PAY_TO_APPLY, 0.05), 0.4, 150, 3000));

        TrustAssessment trust = lenient.assess(new TrustScorer.Input("Instabug", "Backend Engineer",
                DESCRIPTION + " Pay a small fee for the training kit.", "https://acme.com/jobs/1", null, Level.UNKNOWN));

        assertThat(trust.score()).isEqualTo(0.95);
        assertThat(trust.lowTrust()).isTrue();
    }

    @Test
    void anotherSignalLandingExactlyOnTheThresholdIsNotLowTrust() {
        TrustScorer scorer = new TrustScorer(new TrustWeights(Map.of(TrustFlag.NO_COMPANY, 0.6), 0.4, 150, 3000));

        TrustAssessment trust = scorer.assess(new TrustScorer.Input(null, "Backend Engineer", DESCRIPTION,
                "https://acme.com/jobs/1", null, Level.UNKNOWN));

        assertThat(trust.score()).isEqualTo(0.4);
        assertThat(trust.lowTrust()).isFalse();
    }

    @Test
    void weightsComeFromConfiguration() {
        TrustScorer lenient = new TrustScorer(new TrustWeights(Map.of(TrustFlag.NO_COMPANY, 0.05), 0.4, 150, 3000));

        TrustAssessment trust = lenient.assess(new TrustScorer.Input(null, "Backend Engineer", DESCRIPTION,
                "https://acme.com/jobs/1", null, Level.UNKNOWN));

        assertThat(trust.score()).isEqualTo(0.95);
        assertThat(trust.flags()).containsExactly(TrustFlag.NO_COMPANY);
    }
}
