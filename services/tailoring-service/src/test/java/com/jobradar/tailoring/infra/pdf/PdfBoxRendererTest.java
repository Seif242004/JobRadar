package com.jobradar.tailoring.infra.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvComposer;
import com.jobradar.tailoring.domain.cv.CvDocument;
import com.jobradar.tailoring.domain.cv.CvDocument.Contact;
import com.jobradar.tailoring.domain.cv.CvDocument.EntriesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.Entry;
import com.jobradar.tailoring.domain.profile.Profile;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.junit.jupiter.api.Test;

class PdfBoxRendererTest {

    private final PdfBoxRenderer renderer = new PdfBoxRenderer();
    private final PdfBoxTextReader reader = new PdfBoxTextReader();
    private final Profile profile = Fixtures.profile();

    @Test
    void rendersAnA4PageWhoseTextLayerAParserCanRead() throws Exception {
        CvDocument document = CvComposer.compose(profile,
                List.of(Fixtures.E1, Fixtures.E2, Fixtures.P1, Fixtures.S1), "Computer engineering student");

        RenderedPdf pdf = renderer.render(document);

        assertThat(pdf.renderer()).isEqualTo("pdfbox");
        assertThat(pdf.pages()).isEqualTo(1);
        try (PDDocument doc = Loader.loadPDF(pdf.bytes())) {
            assertThat(doc.getPage(0).getMediaBox().getWidth()).isEqualTo(595.27563f, org.assertj.core.data.Offset.offset(0.1f));
            assertThat(doc.getDocumentInformation().getTitle()).isEqualTo("Jane Doe - CV");
        }
        String text = reader.text(pdf.bytes());
        assertThat(text).contains("JANE DOE", "jane@example.com", "EXPERIENCE", "EDUCATION", "SKILLS",
                "Built Spring Boot REST APIs in Java backed by PostgreSQL", "Computer engineering student");
        // The title and its right-aligned dates read as one line.
        assertThat(text).containsPattern("Acme . Backend Intern +Jun 2025 . Sep 2025");
        // Only the profile's words and the headings: the unconfirmed draft is nowhere.
        assertThat(text).doesNotContain("Google");
    }

    @Test
    void contactsWithAUrlAreClickable() throws Exception {
        RenderedPdf pdf = renderer.render(CvComposer.compose(profile, List.of(Fixtures.E1), null));
        try (PDDocument doc = Loader.loadPDF(pdf.bytes())) {
            List<String> uris = new ArrayList<>();
            for (PDAnnotation annotation : doc.getPage(0).getAnnotations()) {
                if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI uri) {
                    uris.add(uri.getURI());
                }
            }
            assertThat(uris).containsExactly("mailto:jane@example.com", "tel:+201000000000", "https://github.com/janedoe");
        }
    }

    @Test
    void charactersHelveticaCannotShowAreReplacedInsteadOfFailingTheCv() {
        CvDocument document = new CvDocument("Zoë Łukasz", null, List.of(new Contact("a@b.co", null)),
                List.of(new EntriesSection("Experience", List.of(new Entry("Café → Bistro", null, null,
                        List.of("Cut latency ≥ 40% ✓ with עברית notes 🚀"))))),
                List.of());

        String text = reader.text(renderer.render(document).bytes());

        assertThat(text).contains("ZOË ŁUKASZ".replace("Ł", "L"), "Café -> Bistro",
                "Cut latency >= 40% v with");
        assertThat(text).doesNotContain("→", "≥");
    }

    @Test
    void contentLongerThanAPageFlowsOntoMorePages() {
        List<String> bullets = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            bullets.add("Bullet number " + i + " describing work in enough words to take a whole line of the page");
        }
        CvDocument document = new CvDocument("Jane", null, List.of(),
                List.of(new EntriesSection("Experience", List.of(new Entry("Acme", "2025", "Intern", bullets)))),
                List.of());

        RenderedPdf pdf = renderer.render(document);

        assertThat(pdf.pages()).isGreaterThan(1);
        assertThat(reader.text(pdf.bytes())).contains("Bullet number 79");
    }

    @Test
    void longBulletsWrapWithinTheMargins() {
        String longBullet = "word ".repeat(60).strip();
        CvDocument document = new CvDocument("Jane", null, List.of(),
                List.of(new EntriesSection("Projects", List.of(new Entry("Thing", null, null, List.of(longBullet))))),
                List.of());
        String text = reader.text(renderer.render(document).bytes());
        assertThat(text.lines().filter(l -> l.contains("word")).count()).isGreaterThan(1);
        assertThat(text.replaceAll("\\s+", " ")).contains(longBullet);
    }

    @Test
    void skillRowsSplitTheCategoryFromTheItems() {
        PdfBoxRenderer.Fonts fonts = new PdfBoxRenderer.Fonts();
        assertThat(PdfBoxRenderer.skillRow(fonts, "Languages: Java, Python"))
                .extracting(PdfBoxRenderer.Run::text).containsExactly("Languages:", " Java, Python");
        assertThat(PdfBoxRenderer.skillRow(fonts, "No category")).hasSize(1);
    }
}
