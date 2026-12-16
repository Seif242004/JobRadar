package com.jobradar.profile.application;

import static com.jobradar.profile.application.Fixtures.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.PdfTextExtractor;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.HeaderValues;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.util.unit.DataSize;

class CvPdfImportServiceTest {

    private static final byte[] PDF = "%PDF-1.7 fake body".getBytes(StandardCharsets.US_ASCII);
    private static final String TEXT = """
            Jane Doe
            Cairo, Egypt | jane.doe@example.com

            EXPERIENCE
            Acme Corp — Backend Intern                                   Jun 2025 – Sep 2025
            • Built 15+ REST services with Spring Boot and PostgreSQL.
            • Cut p95 latency by 40% by adding Redis caching.
            """;

    private final UUID userId = UUID.randomUUID();
    private final PdfTextExtractor extractor = mock(PdfTextExtractor.class);
    private final BulletRepository bullets = mock(BulletRepository.class);
    private final HeaderService headerService = mock(HeaderService.class);
    private final ProfileChanges changes = mock(ProfileChanges.class);
    private CvPdfImportService service;

    @BeforeEach
    void setUp() {
        Fixtures.saveReturnsArgument(bullets);
        service = service(ProfileSettings.defaults());
    }

    @Test
    void storesEveryBulletAsADraftAndFillsTheHeader() {
        when(extractor.extractText(PDF)).thenReturn(TEXT);
        when(headerService.fillMissing(eq(userId), any())).thenReturn(true);

        CvPdfImportService.Result result = service.importPdf(userId, PDF);

        assertThat(result.drafts()).extracting(BulletView::text).containsExactly(
                "Built 15+ REST services with Spring Boot and PostgreSQL.",
                "Cut p95 latency by 40% by adding Redis caching.");
        assertThat(result.drafts()).allSatisfy(b -> {
            assertThat(b.status()).isEqualTo(BulletStatus.DRAFT);
            assertThat(b.source()).isEqualTo(BulletSource.PDF_IMPORT);
            assertThat(b.section()).isEqualTo(BulletSection.EXPERIENCE);
        });
        assertThat(result.drafts().getFirst().skills()).containsExactly("REST", "Spring Boot", "PostgreSQL");
        assertThat(result.headerUpdated()).isTrue();
        assertThat(result.truncated()).isFalse();

        ArgumentCaptor<HeaderValues> found = ArgumentCaptor.forClass(HeaderValues.class);
        verify(headerService).fillMissing(eq(userId), found.capture());
        assertThat(found.getValue().fullName()).isEqualTo("Jane Doe");
        assertThat(found.getValue().email()).isEqualTo("jane.doe@example.com");
        // Drafts stay private; only the header change is announced.
        verify(changes).record(userId, ProfileSection.HEADER);
    }

    @Test
    void bulletsTheUserAlreadyHasAreCountedAsDuplicates() {
        when(extractor.extractText(PDF)).thenReturn(TEXT);
        when(bullets.existsByUserIdAndSectionAndText(userId, BulletSection.EXPERIENCE,
                "Cut p95 latency by 40% by adding Redis caching.")).thenReturn(true);

        CvPdfImportService.Result result = service.importPdf(userId, PDF);

        assertThat(result.drafts()).hasSize(1);
        assertThat(result.duplicatesSkipped()).isEqualTo(1);
        verifyNoInteractions(changes);
    }

    @Test
    void rejectsAnEmptyFile() {
        assertProblem(() -> service.importPdf(userId, new byte[0]), HttpStatus.BAD_REQUEST, "empty-file");
    }

    @Test
    void rejectsAFileOverTheLimit() {
        CvPdfImportService small = service(new ProfileSettings(DataSize.ofBytes(8), 0, 0, 0));
        assertProblem(() -> small.importPdf(userId, PDF), HttpStatus.CONTENT_TOO_LARGE, "file-too-large");
        verifyNoInteractions(extractor);
    }

    @Test
    void rejectsSomethingThatIsNotAPdf() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n'};
        assertProblem(() -> service.importPdf(userId, png), HttpStatus.UNSUPPORTED_MEDIA_TYPE, "not-a-pdf");
        verifyNoInteractions(extractor);
    }

    @Test
    void anUnreadablePdfIsUnprocessable() {
        when(extractor.extractText(PDF)).thenThrow(new PdfTextExtractor.UnreadablePdfException("broken", null));
        assertProblem(() -> service.importPdf(userId, PDF), HttpStatus.UNPROCESSABLE_CONTENT, "unreadable-pdf");
    }

    @Test
    void aScannedPdfWithoutTextIsUnprocessable() {
        when(extractor.extractText(PDF)).thenReturn("  \n ");
        assertProblem(() -> service.importPdf(userId, PDF), HttpStatus.UNPROCESSABLE_CONTENT, "pdf-without-text");
        verify(bullets, never()).save(any());
    }

    @Test
    void aHugeCvIsTruncatedToTheDraftLimit() {
        when(extractor.extractText(PDF)).thenReturn(TEXT);
        CvPdfImportService limited = service(new ProfileSettings(null, 0, 0, 1));

        CvPdfImportService.Result result = limited.importPdf(userId, PDF);

        assertThat(result.truncated()).isTrue();
        assertThat(result.drafts()).hasSize(1);
    }

    private CvPdfImportService service(ProfileSettings settings) {
        BulletService bulletService = new BulletService(bullets, mock(BaseCvRepository.class), Fixtures.enricher(),
                mock(ProfileProvisioningService.class), changes, settings, Fixtures.CLOCK);
        return new CvPdfImportService(extractor, bulletService, Fixtures.enricher(), headerService, changes, settings);
    }
}
