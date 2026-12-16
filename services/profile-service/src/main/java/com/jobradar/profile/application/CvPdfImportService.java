package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.PdfTextExtractor;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.domain.BulletContent;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.cv.CvTextParser;
import com.jobradar.profile.domain.cv.ParsedCv;
import com.jobradar.starter.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Upload your CV": extracts the PDF's text, parses sections and bullets, and stores every bullet as a
 * draft for the user to review. Header fields found in the PDF only fill fields that are still empty.
 */
@Service
public class CvPdfImportService {

    private static final Logger log = LoggerFactory.getLogger(CvPdfImportService.class);
    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final CvTextParser parser = new CvTextParser();
    private final PdfTextExtractor extractor;
    private final BulletService bulletService;
    private final BulletEnricher enricher;
    private final HeaderService headerService;
    private final ProfileChanges changes;
    private final ProfileSettings settings;

    public CvPdfImportService(PdfTextExtractor extractor, BulletService bulletService, BulletEnricher enricher,
            HeaderService headerService, ProfileChanges changes, ProfileSettings settings) {
        this.extractor = extractor;
        this.bulletService = bulletService;
        this.enricher = enricher;
        this.headerService = headerService;
        this.changes = changes;
        this.settings = settings;
    }

    /**
     * @param drafts            the new draft bullets, to review and confirm
     * @param duplicatesSkipped bullets the user already had
     * @param detectedHeader    header fields found in the PDF (whether or not they were applied)
     * @param headerUpdated     whether empty header fields were filled
     * @param truncated         the PDF had more bullets than one import may create
     */
    public record Result(List<BulletView> drafts, int duplicatesSkipped, HeaderView detectedHeader,
            boolean headerUpdated, boolean truncated) {}

    @Transactional
    public Result importPdf(UUID userId, byte[] pdf) {
        validate(pdf);
        String text;
        try {
            text = extractor.extractText(pdf);
        } catch (PdfTextExtractor.UnreadablePdfException e) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "unreadable-pdf", "Unreadable PDF",
                    "the file could not be read as a PDF (is it encrypted or damaged?)");
        }
        if (text == null || text.isBlank()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "pdf-without-text", "PDF has no text",
                    "no text could be extracted; scanned CVs are not supported yet, please upload a text PDF");
        }
        ParsedCv parsed = parser.parse(text);

        List<BulletContent> contents = new ArrayList<>();
        for (ParsedCv.Bullet bullet : parsed.bullets()) {
            if (bullet.text().length() <= BulletContent.MAX_TEXT_LENGTH) {
                contents.add(enricher.toContent(BulletInput.of(bullet.section(), bullet.group(), bullet.text())));
            }
        }
        boolean truncated = contents.size() > settings.maxDraftsPerImport();
        if (truncated) {
            contents = contents.subList(0, settings.maxDraftsPerImport());
        }
        List<BulletView> drafts = bulletService.addDrafts(userId, contents, BulletSource.PDF_IMPORT);

        ParsedCv.Header h = parsed.header();
        HeaderValues found = new HeaderValues(h.fullName(), null, h.email(), h.phone(), h.location(), h.links(),
                List.of(), h.languages(), List.of());
        boolean headerUpdated = headerService.fillMissing(userId, found);
        if (headerUpdated) {
            changes.record(userId, ProfileSection.HEADER);
        }
        // Counts only: CV text and contact details stay out of the logs.
        log.info("CV PDF imported for user {}: {} parsed, {} drafts, header updated {}", userId,
                parsed.bullets().size(), drafts.size(), headerUpdated);
        return new Result(drafts, contents.size() - drafts.size(), HeaderView.of(found), headerUpdated, truncated);
    }

    private void validate(byte[] pdf) {
        if (pdf == null || pdf.length == 0) {
            throw ApiException.badRequest("empty-file", "Empty file", "the uploaded file is empty");
        }
        if (pdf.length > settings.maxPdfSize().toBytes()) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "file-too-large", "File too large",
                    "a CV may be at most " + settings.maxPdfSize().toMegabytes() + " MB");
        }
        if (!startsWith(pdf, PDF_MAGIC)) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "not-a-pdf", "Not a PDF",
                    "only PDF files can be imported");
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
