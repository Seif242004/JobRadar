package com.jobradar.tailoring.api;

import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.domain.cv.CvDocument;
import com.jobradar.tailoring.domain.cv.CvDocument.Contact;
import com.jobradar.tailoring.domain.cv.CvDocument.CvSection;
import com.jobradar.tailoring.domain.cv.CvDocument.EntriesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.Entry;
import com.jobradar.tailoring.domain.cv.CvDocument.LinesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.SkillsSection;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Turns a CV the web app already tailored on the device into a PDF file. The browser's own print
 * dialog does nothing in an iPhone home-screen app, so CV studio sends the finished CV here and hands
 * the file to the share sheet instead. The CV is laid out with the same renderer as stored CV
 * versions and nothing is kept: the request is rendered and answered.
 */
@RestController
class CvRenderController {

    private final PdfRenderer renderer;

    CvRenderController(PdfRenderer renderer) {
        this.renderer = renderer;
    }

    @PostMapping(path = "/cv-render", produces = MediaType.APPLICATION_PDF_VALUE)
    @Operation(summary = "Lay out a CV you send as a PDF; nothing is stored")
    ResponseEntity<byte[]> render(CurrentUser user, @Valid @RequestBody RenderRequest request) {
        CvDocument document = new CvDocument(request.name(), blankToNull(request.headline()),
                request.contacts().stream().map(c -> new Contact(c.text(), linkOrNull(c.url()))).toList(),
                request.sections().stream().map(CvRenderController::section).toList(), List.of());
        byte[] bytes = renderer.render(document).bytes();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename(request.filename())).build().toString())
                .body(bytes);
    }

    private static CvSection section(SectionBody s) {
        return switch (s.kind()) {
            case "entries" -> new EntriesSection(s.title(), s.entries().stream()
                    .map(e -> new Entry(e.title(), nullToEmpty(e.dates()), blankToNull(e.subtitle()), e.bullets()))
                    .toList());
            case "skills" -> new SkillsSection(s.title(), s.rows());
            case "lines" -> new LinesSection(s.title(), s.lines());
            default -> throw ApiException.badRequest("invalid-section", "Invalid section",
                    "kind must be entries, skills or lines");
        };
    }

    /** A plain file name ending in .pdf; anything odd falls back to "CV.pdf". */
    static String filename(String requested) {
        if (requested == null) {
            return "CV.pdf";
        }
        String base = requested.strip().replaceAll("(?i)\\.pdf$", "").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "")
                .replaceAll("\\s+", " ").strip();
        if (base.isEmpty()) {
            return "CV.pdf";
        }
        return (base.length() > 100 ? base.substring(0, 100).strip() : base) + ".pdf";
    }

    /** Only web and mail links become clickable in the PDF; anything else stays plain text. */
    static String linkOrNull(String url) {
        if (url == null) {
            return null;
        }
        String u = url.strip();
        String lower = u.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:") ? u : null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    record RenderRequest(@NotNull @Size(max = 200) String name, @Size(max = 300) String headline,
            @NotNull @Size(max = Limits.CONTACTS) List<@Valid ContactBody> contacts,
            @NotNull @Size(max = Limits.SECTIONS) List<@Valid SectionBody> sections,
            @Size(max = 200) String filename) {}

    record ContactBody(@NotNull @Size(max = 300) String text, @Size(max = 500) String url) {}

    /** One section; which list is read depends on {@code kind}, the others may be left empty. */
    record SectionBody(@NotBlank @Pattern(regexp = "entries|skills|lines") String kind,
            @NotNull @Size(max = 120) String title,
            @Size(max = Limits.ENTRIES) List<@Valid EntryBody> entries,
            @Size(max = Limits.ROWS) List<@NotNull @Size(max = 600) String> rows,
            @Size(max = Limits.ROWS) List<@NotNull @Size(max = 2000) String> lines) {
        SectionBody {
            entries = entries == null ? List.of() : entries;
            rows = rows == null ? List.of() : rows;
            lines = lines == null ? List.of() : lines;
        }
    }

    record EntryBody(@NotNull @Size(max = 300) String title, @Size(max = 100) String dates,
            @Size(max = 300) String subtitle,
            @NotNull @Size(max = Limits.BULLETS) List<@NotNull @Size(max = 800) String> bullets) {}

    /** What one request may send: a CV of a few pages is far inside these. */
    static final class Limits {
        static final int CONTACTS = 12;
        static final int SECTIONS = 16;
        static final int ENTRIES = 30;
        static final int ROWS = 40;
        static final int BULLETS = 15;

        private Limits() {}
    }
}
