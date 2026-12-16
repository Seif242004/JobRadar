package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.CvTailored;
import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.CvVersionStatus;
import com.jobradar.tailoring.domain.TailorTrigger;
import org.junit.jupiter.api.Test;

class TailoringRunnerTest {

    @Test
    void aSuccessfulRunMarksTheVersionReadyAndPublishesCvTailored() {
        Harness harness = new Harness();
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");
        CvVersion pending = harness.runner.createPending(Fixtures.USER, Fixtures.posting(), null, TailorTrigger.AUTO);
        assertThat(harness.versions.find(pending.id())).get().extracting(CvVersion::status)
                .isEqualTo(CvVersionStatus.PENDING);
        assertThat(pending.postingTitle()).isEqualTo("Backend Engineering Intern");
        assertThat(pending.companyName()).isEqualTo("Initech");

        CvVersion ready = harness.runner.run(pending, Fixtures.profile(), Fixtures.posting());

        assertThat(ready.status()).isEqualTo(CvVersionStatus.READY);
        assertThat(ready.ready()).isTrue();
        assertThat(harness.events).singleElement().isEqualTo(new CvTailored(Fixtures.USER, Fixtures.POSTING,
                pending.id(), ready.atsScore(), "cv/" + Fixtures.USER + "/" + pending.id() + ".pdf"));
    }

    @Test
    void aFailedRunIsRecordedWithAReadableReasonAndRethrown() {
        Harness harness = new Harness(document -> new RenderedPdf(new byte[0], 3, "fake"));
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");
        CvVersion pending = harness.runner.createPending(Fixtures.USER, Fixtures.posting(), null,
                TailorTrigger.ON_DEMAND);

        assertThatThrownBy(() -> harness.runner.run(pending, Fixtures.profile(), Fixtures.posting()))
                .isInstanceOf(CvDoesNotFitException.class);

        CvVersion failed = harness.versions.find(pending.id()).orElseThrow();
        assertThat(failed.status()).isEqualTo(CvVersionStatus.FAILED);
        assertThat(failed.error()).isNotBlank();
        assertThat(harness.events).isEmpty();
    }

    @Test
    void errorMessagesNameTheCauseWithoutInternals() {
        assertThat(TailoringRunner.errorMessage(new DownstreamException("profile-service",
                DownstreamException.UNAVAILABLE, "connect timed out to 10.0.0.3")))
                .isEqualTo("profile-service was unavailable; try again later");
        assertThat(TailoringRunner.errorMessage(new CvStorage.StorageException("s3 said no", null)))
                .isEqualTo("the PDF could not be stored; try again later");
        assertThat(TailoringRunner.errorMessage(new IllegalStateException("NPE at line 3")))
                .isEqualTo("tailoring failed unexpectedly; try again later");
    }
}
