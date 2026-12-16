package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.SelectionMethod;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.infra.pdf.PdfBoxTextReader;
import java.util.Optional;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

class TailoringPipelineTest {

    private static final UUID VERSION = Fixtures.id("cf1");

    private final Harness harness = new Harness();
    private final Profile profile = Fixtures.profile();

    @Test
    void anLlmSelectionBecomesAStoredOnePagePdfWithItsAtsScore() throws Exception {
        harness.chat.reply("{\"bulletIds\": [\"b2\", \"b1\", \"b3\", \"b8\"], \"headlineId\": \"h2\"}");

        TailoredCv cv = harness.pipeline.tailor(VERSION, profile, Fixtures.posting(), Optional.empty());

        assertThat(cv.method()).isEqualTo(SelectionMethod.LLM);
        assertThat(cv.model()).isEqualTo("test-model");
        assertThat(cv.fallbackReason()).isNull();
        assertThat(cv.baseCvId()).isEqualTo(Fixtures.BACKEND_CV);
        // The model's choice, arranged by the balancer into the CV's usual shape.
        assertThat(cv.bulletIds()).containsExactlyInAnyOrder(Fixtures.E2, Fixtures.E1, Fixtures.E3, Fixtures.S1);
        assertThat(cv.headline()).isEqualTo("Backend developer focused on reliable Java services");
        assertThat(cv.pageCount()).isEqualTo(1);
        assertThat(cv.renderer()).isEqualTo("pdfbox");
        assertThat(cv.pdfKey()).isEqualTo("cv/" + Fixtures.USER + "/" + VERSION + ".pdf");

        byte[] pdf = harness.storage.objects.get(cv.pdfKey());
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
        }
        String text = new PdfBoxTextReader().text(pdf);
        assertThat(text).contains("Containerised four services", "Backend developer focused")
                .doesNotContain("Led a team of 50 engineers", "C++ ray tracer");
        // The score is computed from the text layer a parser reads, so its keywords are really in the PDF.
        assertThat(cv.ats().score()).isBetween(1.0, 100.0);
        assertThat(cv.ats().matched()).contains("Java", "Docker").allSatisfy(k ->
                assertThat(text.toLowerCase()).contains(k.toLowerCase()));
        assertThat(cv.ats().missing()).hasSizeLessThanOrEqualTo(harness.settings.maxMissingKeywords());
        // Every base CV was scored and cached for GET /ats on the way.
        assertThat(harness.reports.rows).singleElement().satisfies(row -> assertThat(row.scores()).hasSize(2));
    }

    @Test
    void anUnusableModelFallsBackToTheDeterministicRanking() {
        harness.chat.fail(new DownstreamException("llm-gateway", DownstreamException.UNAVAILABLE, "down"));

        TailoredCv cv = harness.pipeline.tailor(VERSION, profile, Fixtures.posting(), Optional.empty());

        assertThat(cv.method()).isEqualTo(SelectionMethod.FALLBACK);
        assertThat(cv.model()).isNull();
        assertThat(cv.fallbackReason()).isEqualTo("llm:unavailable");
        assertThat(cv.bulletIds()).contains(Fixtures.E1, Fixtures.E2).doesNotContain(Fixtures.DRAFT);
        // The header's own headline, never one the code made up.
        assertThat(cv.headline()).isEqualTo(profile.header().headline());
        assertThat(cv.pageCount()).isEqualTo(1);
        assertThat(harness.storage.objects).containsKey(cv.pdfKey());
    }

    @Test
    void theBaseCvTheUserAskedForWins() {
        harness.chat.fail(new DownstreamException("llm-gateway", DownstreamException.UNAVAILABLE, "down"));
        TailoredCv cv = harness.pipeline.tailor(VERSION, profile, Fixtures.posting(),
                Optional.of(Fixtures.GRAPHICS_CV));
        assertThat(cv.baseCvId()).isEqualTo(Fixtures.GRAPHICS_CV);
    }
}
