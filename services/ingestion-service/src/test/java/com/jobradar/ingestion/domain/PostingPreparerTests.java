package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.support.Postings;
import org.junit.jupiter.api.Test;

class PostingPreparerTests {

    private final PostingPreparer preparer = Postings.preparer();

    @Test
    void normalisesDetectsTheChannelAndScores() {
        RawPosting raw = new RawPosting("lever", "Bosta:1", "  Bosta ", "Junior   Backend\nEngineer", "Cairo (Hybrid)", null,
                Postings.DESCRIPTION, ApplyChannel.ATS, "https://jobs.lever.co/Bosta/1/apply?utm_source=x", null, null,
                "Full-time");

        PreparedPosting prepared = preparer.prepare(raw);

        assertThat(prepared.title()).isEqualTo("Junior Backend Engineer");
        assertThat(prepared.companyName()).isEqualTo("Bosta");
        assertThat(prepared.companyKey()).isEqualTo("bosta");
        assertThat(prepared.level()).isEqualTo(Level.JUNIOR);
        assertThat(prepared.jobType()).isEqualTo(JobType.FULL_TIME);
        assertThat(prepared.remotePolicy()).isEqualTo(RemotePolicy.HYBRID);
        assertThat(prepared.apply().channel()).isEqualTo(ApplyChannel.ATS);
        assertThat(prepared.apply().applyUrl()).isEqualTo("https://jobs.lever.co/Bosta/1/apply");
        assertThat(prepared.contentHash()).isEqualTo(PostingNormalizer.contentHash("Bosta", "Junior Backend Engineer", "Cairo (Hybrid)"));
        assertThat(prepared.trust()).isEqualTo(TrustAssessment.CLEAN);
    }

    @Test
    void readsAnAmpersandThatABoardLeftEscaped() {
        RawPosting raw = new RawPosting("workable", "x", "Lucidya", "Customer &amp Product Marketing Intern", "Egypt", null,
                Postings.DESCRIPTION, ApplyChannel.WEB, "https://apply.workable.com/x/j/1", null, null, null);

        assertThat(preparer.prepare(raw).title()).isEqualTo("Customer & Product Marketing Intern");
    }

    @Test
    void aScamIsStillPreparedButMarkedLowTrust() {
        RawPosting scam = new RawPosting("manual", "text:1", null, "Data entry from home",
                null, null, "Pay a registration fee of 200 EGP, then message us on WhatsApp", null, null, null, null, null);

        PreparedPosting prepared = preparer.prepare(scam);

        assertThat(prepared.trust().lowTrust()).isTrue();
        assertThat(prepared.trust().flags()).contains(TrustFlag.PAY_TO_APPLY, TrustFlag.CONTACT_ONLY_WHATSAPP_OR_TELEGRAM);
    }

    @Test
    void overlongDescriptionsAreCut() {
        PostingPreparer small = new PostingPreparer(new TrustScorer(TrustWeights.defaults()), 200);
        RawPosting raw = Postings.raw("greenhouse", "a:1", "Acme", "Engineer", "https://acme.com/1")
                .withDescription("x".repeat(1000));

        assertThat(small.prepare(raw).description()).hasSize(200);
    }

    @Test
    void aPostingWithoutATitleIsRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> preparer.prepare(Postings.withTitle(
                        Postings.raw("greenhouse", "a:1", "Acme", "x", "https://acme.com/1"), "  ")));
    }
}
