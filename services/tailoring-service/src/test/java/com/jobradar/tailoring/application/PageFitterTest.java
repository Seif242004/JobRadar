package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvDocument;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.CvHeader;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import com.jobradar.tailoring.infra.pdf.PdfBoxRenderer;
import com.jobradar.tailoring.infra.pdf.PdfBoxTextReader;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

/** The page-fit loop with the real PDFBox renderer: the result is exactly one A4 page. */
class PageFitterTest {

    private final PdfBoxTextReader reader = new PdfBoxTextReader();

    /** Jobs of four long bullets each, ranked job by job: far more than one page holds. */
    private static Profile longProfile(int jobs) {
        List<ProfileBullet> bullets = new ArrayList<>();
        List<CvHeader.GroupDetail> groups = new ArrayList<>();
        int position = 0;
        for (int job = 0; job < jobs; job++) {
            String group = "Company " + job;
            groups.add(new CvHeader.GroupDetail(group, "2020 – 2021", "Engineer"));
            for (int i = 0; i < 4; i++) {
                bullets.add(Fixtures.bullet(UUID.randomUUID(), BulletSection.EXPERIENCE, group,
                        "Rank " + position + " delivered a measurable improvement to a production system that many "
                                + "customers relied on every single day",
                        List.of(), 3, position++));
            }
        }
        CvHeader header = Fixtures.header();
        CvHeader withGroups = new CvHeader(header.fullName(), header.headline(), header.email(), header.phone(),
                header.location(), header.links(), header.education(), header.languages(), groups);
        return new Profile(Fixtures.USER, withGroups, bullets, List.of(), List.of());
    }

    @Test
    void dropsTheLowestRankedBulletsUntilTheCvFitsOnExactlyOnePage() throws Exception {
        Profile profile = longProfile(20);
        List<UUID> ranked = profile.bullets().stream().map(ProfileBullet::id).toList();

        PageFitter.Fitted fitted = new PageFitter(new PdfBoxRenderer()).fit(profile, ranked, "Headline");

        assertThat(fitted.pdf().pages()).isEqualTo(1);
        try (PDDocument doc = Loader.loadPDF(fitted.pdf().bytes())) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
        }
        assertThat(fitted.dropped()).isPositive();
        // What stayed is the top of the ranking, in order.
        assertThat(fitted.bulletIds()).containsExactlyElementsOf(ranked.subList(0, fitted.bulletIds().size()));
        String text = reader.text(fitted.pdf().bytes());
        assertThat(text).contains("Rank 0 delivered").doesNotContain("Rank " + (ranked.size() - 1) + " delivered");
        // The longest fitting prefix: one more bullet would not fit.
        PageFitter.Fitted oneMore = new PageFitter(new PdfBoxRenderer()).fit(profile,
                ranked.subList(0, fitted.bulletIds().size() + 1), "Headline");
        assertThat(oneMore.dropped()).isEqualTo(1);
    }

    @Test
    void aCvThatAlreadyFitsIsRenderedOnce() {
        AtomicInteger renders = new AtomicInteger();
        PdfRenderer counting = document -> {
            renders.incrementAndGet();
            return new RenderedPdf(new byte[0], 1, "fake");
        };
        PageFitter.Fitted fitted = new PageFitter(counting).fit(Fixtures.profile(), List.of(Fixtures.E1, Fixtures.E2),
                null);
        assertThat(renders).hasValue(1);
        assertThat(fitted.dropped()).isZero();
    }

    @Test
    void usesABinarySearchNotOneRenderPerBullet() {
        AtomicInteger renders = new AtomicInteger();
        PdfRenderer tenBulletsPerPage = document -> {
            renders.incrementAndGet();
            return new RenderedPdf(new byte[0], document.bulletIds().size() <= 10 ? 1 : 2, "fake");
        };
        Profile profile = longProfile(10);
        List<UUID> ranked = profile.bullets().stream().map(ProfileBullet::id).toList();

        PageFitter.Fitted fitted = new PageFitter(tenBulletsPerPage).fit(profile, ranked, null);

        assertThat(fitted.bulletIds()).hasSize(10);
        assertThat(renders.get()).isLessThanOrEqualTo(8);
    }

    @Test
    void aHeaderThatOverflowsAloneCannotBeFitted() {
        PdfRenderer alwaysTwoPages = document -> new RenderedPdf(new byte[0], 2, "fake");
        assertThatThrownBy(() -> new PageFitter(alwaysTwoPages).fit(Fixtures.profile(),
                List.of(Fixtures.E1, Fixtures.E2), null))
                .isInstanceOf(CvDoesNotFitException.class);
    }

    @Test
    void theDocumentOfTheFittedPdfIsReturned() {
        PageFitter.Fitted fitted = new PageFitter(new PdfBoxRenderer()).fit(Fixtures.profile(),
                List.of(Fixtures.E1, Fixtures.P1), "Computer engineering student");
        CvDocument document = fitted.document();
        assertThat(document.headline()).isEqualTo("Computer engineering student");
        assertThat(document.bulletIds()).containsExactly(Fixtures.E1, Fixtures.P1);
    }
}
